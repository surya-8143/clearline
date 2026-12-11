package dev.clearline.bank;
import java.time.LocalDate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;

@RestController
class Statements {
    private final JdbcClient db;
    private final ObjectMapper json;
    Statements(JdbcClient db,ObjectMapper json){this.db=db;this.json=json;}
    @GetMapping(value="/internal/v1/statements/clearing",produces="application/x-ndjson")
    String clearing(@RequestParam LocalDate date) {
        var rows=db.sql("""
          select j.txn_ref as "txnRef", j.leg, p.account_id as "accountId",abs(p.delta_minor) as "amountMinor",
                 case when p.delta_minor<0 then 'CREDIT' else 'DEBIT' end as direction,to_char(j.recorded_at at time zone 'UTC','YYYY-MM-DD"T"HH24:MI:SS.US"Z"') as "postedAt"
          from journal j join posting p on p.journal_id=j.id join account a on a.id=p.account_id
          where a.kind='CUSTOMER' and j.leg<>'SEED' and j.recorded_at>=?::date::timestamp at time zone 'UTC'
            and j.recorded_at<(?::date+1)::timestamp at time zone 'UTC' order by j.id
          """).params(date,date).query().listOfRows();
        var out=new StringBuilder();rows.forEach(row->out.append(json.writeValueAsString(row)).append('\n'));return out.toString();
    }
}
