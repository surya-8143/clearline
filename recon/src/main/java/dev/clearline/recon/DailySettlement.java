package dev.clearline.recon;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static dev.clearline.recon.Matcher.*;

@RestController
class DailySettlement {
    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final RestClient http;
    private final ObjectMapper json;
    private final Map<String,String> banks;
    private final String switchUrl;
    private final Path reports;
    DailySettlement(JdbcClient db,TransactionTemplate tx,RestClient http,ObjectMapper json,
         @Value("${ALPHA_URL}") String alpha,@Value("${BETA_URL}") String beta,@Value("${SWITCH_URL}") String switchUrl,
         @Value("${REPORT_DIR:.local/reports}") String folder,io.micrometer.core.instrument.MeterRegistry meters) {
        meters.gauge("clearline.recon.breaks.open",db,c->c.sql("select coalesce(sum(jsonb_array_length(result->'breaks')),0) from daily_run").query(Double.class).single());
        this.db=db;this.tx=tx;this.http=http;this.json=json;this.switchUrl=switchUrl;
        banks=Map.of("ALPHA",alpha,"BETA",beta); reports=Path.of(folder);
    }
    @Scheduled(cron="0 10 0 * * *",zone="UTC")
    void nightly(){run(LocalDate.now(ZoneOffset.UTC).minusDays(1),"scheduler",true);}
    @PostMapping("/admin/v1/recon/run")
    Result trigger(@RequestParam LocalDate date,@RequestParam(defaultValue="false") boolean repair,HttpServletRequest request) {
        return run(date,(String)request.getAttribute("actor"),repair);
    }
    @GetMapping("/admin/v1/recon/breaks")
    List<Finding> breaks(@RequestParam LocalDate date,@RequestParam(required=false) String kind) {
        return stored(date).breaks().stream().filter(f->kind==null || f.kind().equals(kind)).toList();
    }
    @GetMapping("/admin/v1/recon/positions")
    Map<String,java.math.BigInteger> positions(@RequestParam LocalDate date){return stored(date).netMinor();}
    private Result stored(LocalDate date){
        return db.sql("select result::text from daily_run where business_date=?").param(date).query(String.class).optional()
                .map(s->json.readValue(s,Result.class)).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    synchronized Result run(LocalDate date,String actor,boolean repair) {
        Result result=tx.execute(ignored->{
            db.sql("select pg_advisory_xact_lock(12345,?)").param(Math.toIntExact(date.toEpochDay())).query().singleRow();
            Map<UUID,Payment> payments=new HashMap<>(); Map<Key,Line> legs=new HashMap<>();
            for(LocalDate d:List.of(date.minusDays(1),date,date.plusDays(1))) {
                fetch(switchUrl+"/internal/v1/settlement?date="+d,Payment.class,p->payments.put(p.txnRef(),p));
                banks.forEach((bank,url)->fetch(url+"/internal/v1/statements/clearing?date="+d,Line.class,
                    line->legs.put(new Key(line.txnRef(),bank,line.leg()),line)));
            }
            var daily=Matcher.check(date,Instant.now(),payments,legs);
            if(repair) for(var f:daily.breaks()){
                if(!f.kind().equals("MISSING_AT_BANK") || !Set.of("CREDIT","DEBIT_REVERSAL").contains(f.leg())) continue;
                if(daily.breaks().stream().filter(g->g.txnRef().equals(f.txnRef())).count()!=1) continue;
                var p=payments.get(f.txnRef());
                String url=banks.get(f.bank())+"/internal/v1/transfers/"+p.txnRef();
                String state=http.get().uri(url+"/attempts/"+f.leg()).retrieve().body(String.class);
                if(!"NOT_FOUND".equals(state)) continue;
                boolean credit=f.leg().equals("CREDIT");
                http.post().uri(url+(credit?"/credit":"/debit/reverse"))
                    .body(Map.of("accountId",credit?p.payeeAccount():p.payerAccount(),"amountMinor",p.amountMinor(),"currency",p.currency()))
                    .retrieve().toBodilessEntity();
                audit(actor,"REPAIR_"+f.leg(),p.txnRef().toString());
            }
            db.sql("""
                    insert into daily_run values (?,now(),?::jsonb) on conflict(business_date)
                    do update set checked_at=excluded.checked_at,result=excluded.result
                    """).params(date,json.writeValueAsString(daily)).update();
            audit(actor,"DAILY_SETTLEMENT",date.toString());
            return daily;
        });
        try {
            Files.createDirectories(reports);
            var file=Files.createTempFile(reports,"recon-",".tmp");
            var out=new StringBuilder("# Settlement for "+date+"\n\nPayments checked: "+result.payments()+"\n\n| Bank | Net minor units |\n| --- | ---: |\n");
            result.netMinor().forEach((bank,net)->out.append("| ").append(bank).append(" | ").append(net).append(" |\n"));
            out.append("\nBreaks: ").append(result.breaks().size()).append("\n");
            result.breaks().forEach(f->out.append("\n- ").append(f.kind()).append(" ").append(f.txnRef()).append(" ").append(f.bank()).append(" ").append(f.leg()));
            Files.writeString(file,out);Files.move(file,reports.resolve("recon-"+date+".md"),StandardCopyOption.REPLACE_EXISTING);
        } catch(IOException e){throw new UncheckedIOException(e);}
        return result;
    }
    private void audit(String actor,String action,String target){
        db.sql("insert into recon_action(actor,action,target) values (?,?,?)").params(actor,action,target).update();
    }
    private <T> void fetch(String endpoint,Class<T> type,java.util.function.Consumer<T> consumer) {
        http.get().uri(endpoint).exchange((request,response)->{
            if(!response.getStatusCode().is2xxSuccessful()) throw new IOException("Statement unavailable: "+response.getStatusCode());
            try(var reader=new BufferedReader(new InputStreamReader(response.getBody(),java.nio.charset.StandardCharsets.UTF_8))){
                for(String line;(line=reader.readLine())!=null;) if(!line.isBlank()) consumer.accept(json.readValue(line,type));
            }
            return null;
        });
    }
}
