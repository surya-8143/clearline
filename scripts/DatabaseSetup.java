import java.sql.*;
import java.util.List;

/** Provision independent local demo owners, or inspect the populated bank ledgers. */
class DatabaseSetup {
    static Connection open(String database) throws SQLException {
        return DriverManager.getConnection("jdbc:postgresql://127.0.0.1:"+System.getenv("PGPORT")+"/"+database,
                "postgres",System.getenv("PGPASSWORD"));
    }
    public static void main(String[] args) throws Exception {
        if(args.length>0 && args[0].equals("audit")) {
            for(String bank:List.of("bank_alpha","bank_beta")) audit(bank);
            return;
        }
        try(var conn=open("postgres")) {
            for(String name:List.of("bank_alpha","bank_beta","switch_db","notifier_db","recon_db")) {
                String role=name+"_app";
                // All identifiers are fixed above. The launcher generates alphanumeric hex secrets.
                String password=System.getenv("PASSWORD_"+name);
                if(!password.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Missing database credential");
                try(var stmt=conn.createStatement()) {
                    if(!exists(conn,"select 1 from pg_roles where rolname=?",role))
                        stmt.execute("create role "+role+" login password '"+password+"'");
                    if(!exists(conn,"select 1 from pg_database where datname=?",name))
                        stmt.execute("create database "+name+" owner "+role);
                    stmt.execute("revoke connect on database "+name+" from public");
                    stmt.execute("grant connect on database "+name+" to "+role);
                }
            }
        }
    }
    static boolean exists(Connection conn,String sql,String value) throws SQLException {
        try(var stmt=conn.prepareStatement(sql)) { stmt.setString(1,value); try(var rs=stmt.executeQuery()){return rs.next();} }
    }
    static void audit(String bank) throws SQLException {
        try(var conn=open(bank);var stmt=conn.createStatement();var rows=stmt.executeQuery("""
            select
              (select coalesce(sum(balance_minor),0) from account where kind<>'MINT') as held,
              (select coalesce(sum(p.delta_minor),0) from posting p join journal j on j.id=p.journal_id
                join account a on a.id=p.account_id where j.leg='SEED' and a.kind='CUSTOMER') as seeded,
              (select count(*) from (select j.id from journal j left join posting p on p.journal_id=j.id
                 group by j.id having count(p.account_id)<>2 or coalesce(sum(p.delta_minor),0)<>0) invalid) as unbalanced,
              (select count(*) from account a where a.balance_minor <>
                 (select coalesce(sum(delta_minor),0) from posting where account_id=a.id)) as drift,
              (select count(*) from attempt where status='PENDING') as unfinished
            """)) {
            rows.next();
            if(rows.getBigDecimal("held").compareTo(rows.getBigDecimal("seeded"))!=0 || rows.getLong("unbalanced")!=0
                    || rows.getLong("drift")!=0 || rows.getLong("unfinished")!=0) throw new IllegalStateException("Ledger audit failed: "+bank);
            System.out.printf("%s: held=%s seeded=%s unbalanced=0 balance_drift=0 pending_attempts=0%n",
                    bank,rows.getBigDecimal("held"),rows.getBigDecimal("seeded"));
        }
    }
}
