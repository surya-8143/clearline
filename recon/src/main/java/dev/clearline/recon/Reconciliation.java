package dev.clearline.recon;

import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import com.fasterxml.jackson.annotation.JsonProperty;

@RestController
class Reconciliation {
    record Payment(String status,@JsonProperty("payer_bank") String payerBank,@JsonProperty("payee_bank") String payeeBank,
                   @JsonProperty("payer_account") UUID payerAccount,@JsonProperty("payee_account") UUID payeeAccount,
                   @JsonProperty("amount_minor") long amountMinor,UUID id,String traceparent) {}
    record Posting(String leg,@JsonProperty("account_id") UUID account,@JsonProperty("amount_minor") long amount) {}
    record Entry(String bank,Posting posting) {}
    private final RestClient http;
    private final JdbcClient db;
    private final Map<String,String> banks;
    private final String switchUrl;
    Reconciliation(RestClient http,JdbcClient db,@Value("${ALPHA_URL}") String alpha,@Value("${BETA_URL}") String beta,
                   @Value("${SWITCH_URL}") String switchUrl) {
        this.http=http; this.db=db; banks=Map.of("ALPHA",alpha,"BETA",beta); this.switchUrl=switchUrl;
    }
    @PostMapping("/admin/v1/recon/payments/{id}")
    Map<String,String> check(@PathVariable UUID id) {
        Payment p=Objects.requireNonNull(http.get().uri(switchUrl+"/internal/v1/payments/"+id).retrieve().body(Payment.class));
        return dev.clearline.common.TraceBridge.within("recon.compare",p.traceparent(),id.toString(),()->compare(p));
    }
    private Map<String,String> compare(Payment p) {
        var id=p.id();
        if(!Set.of("COMPLETED","REVERSED","DECLINED").contains(p.status())) return Map.of("outcome","PENDING");
        Set<Entry> expected=new HashSet<>();
        if(!p.status().equals("DECLINED"))
            expected.add(new Entry(p.payerBank(),new Posting("DEBIT",p.payerAccount(),p.amountMinor())));
        if(p.status().equals("COMPLETED"))
            expected.add(new Entry(p.payeeBank(),new Posting("CREDIT",p.payeeAccount(),p.amountMinor())));
        if(p.status().equals("REVERSED"))
            expected.add(new Entry(p.payerBank(),new Posting("DEBIT_REVERSAL",p.payerAccount(),p.amountMinor())));
        List<Entry> actual=new ArrayList<>();
        banks.forEach((bank,url)-> {
            var legs=Objects.requireNonNull(http.get().uri(url+"/internal/v1/transfers/"+id).retrieve().body(Posting[].class));
            for(var leg:legs) actual.add(new Entry(bank,leg));
        });
        String outcome=expected.size()==actual.size() && expected.equals(new HashSet<>(actual))?"MATCH":"BREAK";
        db.sql("""
                insert into reconciliation(payment_id,switch_status,outcome) values (?,?,?) on conflict(payment_id)
                do update set switch_status=excluded.switch_status,outcome=excluded.outcome,checked_at=now()
                """).params(id,p.status(),outcome).update();
        return Map.of("paymentId",id.toString(),"status",p.status(),"outcome",outcome);
    }
}
