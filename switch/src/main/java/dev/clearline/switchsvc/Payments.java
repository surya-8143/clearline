package dev.clearline.switchsvc;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import tools.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
class Payments {
    record Party(String bank, UUID accountId) {}
    record Command(String clientReference, Party payer, Party payee, long amountMinor, String currency, String remark) {}
    record Accepted(UUID id, boolean replay) {}
    record Existing(UUID id, String bodyHash) {}
    private static final Set<String> BANKS = Set.of("ALPHA","BETA");
    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final byte[] secret;
    @Value("${PAYMENT_DEADLINE_SECONDS:900}") private int deadlineSeconds;
    @Value("${CLIENT_RATE_PER_SECOND:250}") private int allowedRate;
    @Value("${MAX_PAYMENT_MINOR:1000000000}") private long maxPayment;
    private double tokens;
    private long lastRefill;
    private synchronized void takeToken() {
        long now=System.nanoTime();
        tokens=lastRefill==0 ? allowedRate : Math.min(allowedRate,tokens+(now-lastRefill)/1e9*allowedRate);
        lastRefill=now;
        if(tokens<1) throw error(429,"RATE_LIMITED");
        tokens--;
    }

    Payments(JdbcClient db, TransactionTemplate tx, ObjectMapper json, @Value("${CLIENT_SECRET}") String secret) {
        this.db=db; this.tx=tx; this.json=json; this.secret=secret.getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping("/v1/payments")
    ResponseEntity<?> create(HttpServletRequest req, @RequestHeader("Idempotency-Key") String key) throws Exception {
        byte[] body=req.getInputStream().readNBytes(65537);
        if(body.length>65536) throw error(413,"BODY_TOO_LARGE");
        String hash=verify(req,body);
        takeToken();
        Command c;
        try { c=json.readValue(body,Command.class); }
        catch (RuntimeException e) { throw error(400,"VALIDATION_FAILED"); }
        if(c==null || key.isBlank() || key.length()>200 || c.clientReference()==null || c.clientReference().isBlank()
                || c.clientReference().length()>200 || c.amountMinor()<=0 || c.amountMinor()>maxPayment || !"USD".equals(c.currency())
                || c.payer()==null || c.payee()==null || c.payer().accountId()==null || c.payee().accountId()==null)
            throw error(400,"VALIDATION_FAILED");
        if(c.payer().bank()==null || c.payee().bank()==null || !BANKS.contains(c.payer().bank()) || !BANKS.contains(c.payee().bank()))
            throw error(422,"UNKNOWN_BANK");
        Accepted accepted=tx.execute(ignore -> {
            var inserted=db.sql("""
                    insert into payment(client_id,idem_key,body_hash,client_reference,payer_bank,payer_account,
                      payee_bank,payee_account,amount_minor,currency,traceparent,deadline)
                    values ('demo-psp',?,?,?,?,?,?,?,?,?,?,now()+make_interval(secs => ?))
                    on conflict do nothing returning id
                    """).params(key,hash,c.clientReference(),c.payer().bank(),c.payer().accountId(),c.payee().bank(),
                            c.payee().accountId(),c.amountMinor(),c.currency(),dev.clearline.common.TraceBridge.current(),deadlineSeconds).query(UUID.class).optional();
            if(inserted.isPresent()) {
                db.sql("insert into payment_event(payment_id,seq,to_status) values (?,1,'RECEIVED')").param(inserted.get()).update();
                return new Accepted(inserted.get(),false);
            }
            var previous=db.sql("select id,body_hash from payment where client_id='demo-psp' and idem_key=?")
                    .param(key).query(Existing.class).optional().orElseThrow(()->error(409,"DUPLICATE_CLIENT_REFERENCE"));
            if(!previous.bodyHash().equals(hash)) throw error(422,"IDEMPOTENCY_KEY_REUSED");
            return new Accepted(previous.id(),true);
        });
        String prefer=req.getHeader("Prefer");
        int wait=prefer!=null && prefer.matches("wait=[0-5]") ? prefer.charAt(5)-'0' : 0;
        long end=System.nanoTime()+Duration.ofSeconds(wait).toNanos();
        Map<String,Object> view=view(accepted.id());
        while(view.get("status").equals("PROCESSING") && System.nanoTime()<end) {
            Thread.sleep(50);
            view=view(accepted.id());
        }
        return ResponseEntity.status(view.get("status").equals("PROCESSING") ? 202 : 200)
                .header("Location","/v1/payments/"+accepted.id()).header("Idempotent-Replayed",Boolean.toString(accepted.replay())).body(view);
    }

    @GetMapping("/v1/payments/{id}")
    Map<String,Object> read(@PathVariable UUID id,HttpServletRequest req) throws Exception {
        verify(req,new byte[0]);
        takeToken();
        return view(id);
    }

    @GetMapping("/internal/v1/payments/{id}")
    Map<String,Object> internal(@PathVariable UUID id) {
        var rows=db.sql("select id,status,payer_bank,payee_bank,payer_account,payee_account,amount_minor,traceparent from payment where id=?")
                .param(id).query().listOfRows();
        if(rows.isEmpty()) throw error(404,"PAYMENT_NOT_FOUND");
        return rows.getFirst();
    }

    private Map<String,Object> view(UUID id) {
        var rows=db.sql("""
                select p.status,p.amount_minor,p.currency,p.failure_code,e.seq,e.to_status,e.occurred_at
                from payment p join payment_event e on e.payment_id=p.id
                where p.id=? and p.client_id='demo-psp' order by e.seq
                """)
                .param(id).query().listOfRows();
        if(rows.isEmpty()) throw error(404,"PAYMENT_NOT_FOUND");
        var row=rows.getFirst();
        var result=new LinkedHashMap<String,Object>();
        result.put("paymentId",id);
        result.put("status",switch((String)row.get("status")) {
            case "COMPLETED","REVERSED" -> row.get("status");
            case "DECLINED" -> "FAILED";
            case "MANUAL_REVIEW" -> "UNDER_REVIEW";
            default -> "PROCESSING";
        });
        result.put("amountMinor",row.get("amount_minor"));
        result.put("currency",row.get("currency"));
        result.put("failureCode",row.get("failure_code"));
        result.put("timeline",rows.stream().map(event -> Map.of("seq",event.get("seq"),
                "to",event.get("to_status"),"at",event.get("occurred_at"))).toList());
        return result;
    }

    private String verify(HttpServletRequest req,byte[] body) throws Exception {
        String time=req.getHeader("X-Timestamp");
        if(!"demo-psp".equals(req.getHeader("X-Client-Id")) || time==null) throw error(401,"INVALID_SIGNATURE");
        Instant issued;
        try { issued=Instant.parse(time); } catch (java.time.DateTimeException e) { throw error(401,"STALE_TIMESTAMP"); }
        if(Duration.between(issued,Instant.now()).abs().compareTo(Duration.ofMinutes(5))>0) throw error(401,"STALE_TIMESTAMP");
        String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        String path=req.getRequestURI()+(req.getQueryString()==null?"":"?"+req.getQueryString());
        var mac=Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret,"HmacSHA256"));
        byte[] expected=mac.doFinal(String.join("\n",req.getMethod(),path,time,hash).getBytes(StandardCharsets.UTF_8));
        try {
            if(!MessageDigest.isEqual(expected,Base64.getDecoder().decode(Objects.toString(req.getHeader("X-Signature"),""))))
                throw error(401,"INVALID_SIGNATURE");
        } catch(IllegalArgumentException e) { throw error(401,"INVALID_SIGNATURE"); }
        return hash;
    }
    private static ResponseStatusException error(int code,String reason) {
        return new ResponseStatusException(HttpStatusCode.valueOf(code),reason);
    }
}
