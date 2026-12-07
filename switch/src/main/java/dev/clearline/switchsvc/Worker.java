package dev.clearline.switchsvc;

import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
class Worker {
    record Work(UUID id, String status, String payerBank, UUID payerAccount, String payeeBank, UUID payeeAccount,
                long amountMinor, String currency, int failures, boolean expired, UUID lease) {}
    record Result(String status,String declineCode) {}
    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final RestClient http;
    private final Map<String,String> banks;
    Worker(JdbcClient db, TransactionTemplate tx, RestClient http, @Value("${ALPHA_URL}") String alpha,
           @Value("${BETA_URL}") String beta) {
        this.db=db; this.tx=tx; this.http=http; banks=Map.of("ALPHA",alpha,"BETA",beta);
    }

    @Scheduled(fixedDelay=50)
    void sweep() {
        var claims=db.sql("""
                update payment set lease=uuidv7(),lease_until=now()+interval '12 seconds'
                where id=(select id from payment where due_at<=now() and (lease_until is null or lease_until<=now())
                          order by due_at,id limit 1 for update skip locked)
                returning id,status,payer_bank,payer_account,payee_bank,payee_account,amount_minor,currency,failures,
                          deadline<=now() as expired,lease
                """).query(Work.class).list();
        if(claims.isEmpty()) return;
        var work=claims.getFirst();
        Result result=call(work);
        var decision=Saga.step(work.status(),result.status(),result.declineCode(),work.failures(),work.expired());
        boolean changed=!work.status().equals(decision.state());
        int delay=changed?0:Math.min(60,1<<Math.min(6,work.failures()));
        tx.executeWithoutResult(ignore -> {
            var seq=db.sql("""
                    update payment set status=:status,seq=seq+:inc,failures=:failures,lease=null,lease_until=null,
                      due_at=case when :parked then null else now()+make_interval(secs => :delay) end,
                      failure_code=coalesce(:reason,failure_code)
                    where id=:id and lease=:lease returning seq
                    """).param("status",decision.state()).param("inc",changed?1:0).param("failures",changed?0:work.failures()+1)
                    .param("parked",Saga.parked(decision.state())).param("delay",delay)
                    .param("reason",decision.reason(),java.sql.Types.VARCHAR).param("id",work.id()).param("lease",work.lease())
                    .query(Integer.class).optional();
            if(changed && seq.isPresent()) db.sql("insert into payment_event(payment_id,seq,from_status,to_status) values (?,?,?,?)")
                    .params(work.id(),seq.get(),work.status(),decision.state()).update();
        });
    }

    private Result call(Work work) {
        if(work.status().equals("RECEIVED")) return new Result("START",null);
        boolean payer=!work.status().startsWith("CREDIT");
        String leg=payer?"debit":"credit";
        String action=switch(work.status()) {
            case "DEBIT_UNKNOWN","CREDIT_UNKNOWN" -> leg+"/resolve";
            case "REVERSAL_PENDING" -> "debit/reverse";
            default -> leg;
        };
        String url=banks.get(payer?work.payerBank():work.payeeBank())+"/internal/v1/transfers/"+work.id()+"/"+action;
        try {
            var result=http.post().uri(url).body(Map.of("accountId",payer?work.payerAccount():work.payeeAccount(),
                    "amountMinor",work.amountMinor(),"currency",work.currency())).retrieve().body(Result.class);
            return result==null?new Result("UNKNOWN",null):result;
        } catch(RestClientException e) {
            return new Result("UNKNOWN",null);
        }
    }
}
