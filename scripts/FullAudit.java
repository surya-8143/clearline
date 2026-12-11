import java.sql.*;
import java.util.*;

/** Independent cross-database oracle. Execute after all writers have quiesced. */
class FullAudit {
    record Event(UUID id, UUID payment, int seq, String state) {}
    record Leg(String bank, String leg, UUID account, long amount) {}
    static Connection open(String name) throws SQLException {
        return DriverManager.getConnection("jdbc:postgresql://127.0.0.1:"+System.getenv("PGPORT")+"/"+name,
                "postgres", System.getenv("PGPASSWORD"));
    }
    static void check(boolean ok,String message) { if(!ok) throw new IllegalStateException(message); }
    static Set<String> next(String state) {
        return switch(state){
            case "START" -> Set.of("RECEIVED"); case "RECEIVED" -> Set.of("DEBIT_PENDING");
            case "DEBIT_PENDING" -> Set.of("DEBIT_UNKNOWN","CREDIT_PENDING","DECLINED");
            case "DEBIT_UNKNOWN" -> Set.of("CREDIT_PENDING","DECLINED","MANUAL_REVIEW");
            case "CREDIT_PENDING" -> Set.of("COMPLETED","CREDIT_UNKNOWN","REVERSAL_PENDING");
            case "CREDIT_UNKNOWN" -> Set.of("COMPLETED","REVERSAL_PENDING","MANUAL_REVIEW");
            case "REVERSAL_PENDING" -> Set.of("REVERSED");
            case "MANUAL_REVIEW" -> Set.of("DEBIT_UNKNOWN","CREDIT_UNKNOWN");
            default -> Set.of();
        };
    }
    public static void main(String[] args) throws Exception {
        Map<UUID,Set<Leg>> ledger=new HashMap<>(); Set<Event> events=new HashSet<>();
        for(var bank:List.of("ALPHA","BETA")){
            try(var c=open("bank_"+bank.toLowerCase(Locale.ROOT));var s=c.createStatement()){
                try(var res=s.executeQuery("select count(*) from account where kind='CUSTOMER' and balance_minor<0")){
                    res.next();check(res.getInt(1)==0,"Negative customer balance");}
                try(var res=s.executeQuery("""
                    select j.txn_ref,j.leg,p.account_id,abs(p.delta_minor),p.delta_minor
                    from journal j join posting p on p.journal_id=j.id join account a on a.id=p.account_id
                    where a.kind='CUSTOMER' and j.leg<>'SEED'
                    """)){
                    while(res.next()){
                        var id=res.getObject(1,UUID.class); String leg=res.getString(2);
                        check((res.getLong(5)<0)==leg.equals("DEBIT"),"Wrong posting direction "+id);
                        check(ledger.computeIfAbsent(id,k->new HashSet<>()).add(new Leg(bank,leg,res.getObject(3,UUID.class),res.getLong(4))),"Duplicate leg "+id);
                    }
                }
            }
        }
        int payments=0;
        Map<UUID,String> tails=new HashMap<>(); Map<UUID,Integer> lengths=new HashMap<>();
        try(var c=open("switch_db");var s=c.createStatement()){
            try(var r=s.executeQuery("select payment_id,seq,from_status,to_status,event_id,published_at from payment_event order by payment_id,seq")){
                while(r.next()){
                    var id=r.getObject(1,UUID.class);String prior=tails.get(id), state=r.getString(4);
                    check(Objects.equals(prior,r.getString(3)) && next(prior==null?"START":prior).contains(state),"Illegal transition "+id);
                    check(lengths.merge(id,1,Integer::sum)==r.getInt(2) && r.getObject(6)!=null,"Outbox incomplete "+id);
                    tails.put(id,state);events.add(new Event(r.getObject(5,UUID.class),id,r.getInt(2),state));
                }
            }
            try(var r=s.executeQuery("select id,status,payer_bank,payer_account,payee_bank,payee_account,amount_minor,seq from payment")){
                while(r.next()){
                    payments++;
                    var id=r.getObject(1,UUID.class);String state=r.getString(2);long amount=r.getLong(7);
                    check(state.equals(tails.remove(id)) && lengths.remove(id)==r.getInt(8),"Timeline mismatch "+id);
                    Set<Leg> actual=ledger.remove(id);if(actual==null)actual=Set.of();
                    var debit=new Leg(r.getString(3),"DEBIT",r.getObject(4,UUID.class),amount);
                    var credit=new Leg(r.getString(5),"CREDIT",r.getObject(6,UUID.class),amount);
                    var reverse=new Leg(debit.bank(),"DEBIT_REVERSAL",debit.account(),amount);
                    switch(state){
                        case "COMPLETED" -> check(actual.equals(Set.of(debit,credit)),"Completed legs "+id);
                        case "REVERSED" -> check(actual.equals(Set.of(debit,reverse)),"Reversed legs "+id);
                        case "DECLINED" -> check(actual.isEmpty(),"Declined legs "+id);
                        case "MANUAL_REVIEW" -> check(Set.of(debit,credit).containsAll(actual),"Review legs "+id);
                        default -> throw new IllegalStateException("Unfinished payment "+id);
                    }
                }
            }
        }
        check(ledger.isEmpty() && tails.isEmpty(),"Orphan bank or switch history");
        int count=events.size();
        try(var c=open("notifier_db");var s=c.createStatement();var r=s.executeQuery("select event_id,payment_id,seq,status from notification")){
            while(r.next())check(events.remove(new Event(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getInt(3),r.getString(4))),"Unexpected notification");
        }
        check(events.isEmpty(),"Missing notifications: "+events.size());
        System.out.printf("Checked %d payments and %d notifications against both bank ledgers.%n",payments,count);
    }
}
