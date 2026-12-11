package dev.clearline.switchsvc;

import java.time.LocalDate;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@RestController
class Operations {
    private final JdbcClient db;
    private final ObjectMapper json;
    Operations(JdbcClient db,ObjectMapper json){this.db=db;this.json=json;}

    @GetMapping(value="/internal/v1/settlement",produces="application/x-ndjson")
    String settlement(@RequestParam LocalDate date) {
        var rows=db.sql("""
                select id as "txnRef",status,payer_bank as "payerBank",payee_bank as "payeeBank",
                       payer_account as "payerAccount",payee_account as "payeeAccount",amount_minor as "amountMinor",
                       currency,to_char(created_at at time zone 'UTC','YYYY-MM-DD"T"HH24:MI:SS.US"Z"') as "createdAt" from payment
                 where created_at>=?::date::timestamp at time zone 'UTC' and
                       created_at<(?::date+1)::timestamp at time zone 'UTC' order by id
                """).params(date,date).query().listOfRows();
        var out=new StringBuilder();
        rows.forEach(row->out.append(json.writeValueAsString(row)).append('\n'));
        return out.toString();
    }

    @GetMapping("/admin/v1/payments")
    List<Map<String,Object>> list(@RequestParam(defaultValue="MANUAL_REVIEW") String status) {
        return db.sql("select id,status,seq,created_at,deadline from payment where status=? order by created_at limit 200")
                .param(status).query().listOfRows();
    }
    record Reason(String reason) {}
    @PostMapping("/admin/v1/payments/{id}/retry-now")
    @Transactional
    Map<String,Object> retry(@PathVariable UUID id,@RequestBody Reason request,HttpServletRequest caller) {
        if(request.reason()==null || request.reason().isBlank() || request.reason().length()>500)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Reason required (max 500 characters)");
        var rows=db.sql("select status,seq from payment where id=? for update").param(id).query().listOfRows();
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        String state=(String)rows.getFirst().get("status");
        if(state.equals("MANUAL_REVIEW")) {
            String prior=db.sql("select from_status from payment_event where payment_id=? order by seq desc limit 1")
                    .param(id).query(String.class).single();
            if(!Set.of("DEBIT_UNKNOWN","CREDIT_UNKNOWN").contains(prior))
                throw new ResponseStatusException(HttpStatus.CONFLICT,"Cannot safely resume this state");
            int seq=db.sql("""
                    update payment set status=?,seq=seq+1,failures=0,due_at=now(),deadline=now()+interval '15 minutes'
                    where id=? returning seq
                    """).params(prior,id).query(Integer.class).single();
            db.sql("insert into payment_event(payment_id,seq,from_status,to_status) values (?,?,'MANUAL_REVIEW',?)")
                    .params(id,seq,prior).update();
        } else if(Saga.parked(state)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Final payments cannot be restarted");
        } else db.sql("update payment set due_at=now() where id=?").param(id).update();
        db.sql("insert into admin_audit(actor,action,payment_id,reason) values (?,'RETRY_NOW',?,?)")
                .params(caller.getAttribute("actor"),id,request.reason()).update();
        return Map.of("paymentId",id,"scheduled",true);
    }
    @GetMapping("/admin/v1/audit")
    List<Map<String,Object>> audit(){return db.sql("select * from admin_audit order by recorded_at desc limit 200").query().listOfRows();}
}
