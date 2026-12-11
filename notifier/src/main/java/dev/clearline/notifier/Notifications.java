package dev.clearline.notifier;

import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;

@RestController
class Notifications {
    private final JdbcClient db;
    private final ObjectMapper json;
    private final org.springframework.kafka.core.KafkaTemplate<String,String> kafka;
    Notifications(JdbcClient db,ObjectMapper json,org.springframework.kafka.core.KafkaTemplate<String,String> kafka,io.micrometer.core.instrument.MeterRegistry meters) {
        meters.gauge("clearline.dead.letters.open",db,c->c.sql("select count(*) from dead_letter where replayed_at is null").query(Double.class).single());
        this.db=db; this.json=json; this.kafka=kafka;
    }
    record Event(UUID id, UUID payment,int seq,String status,String traceparent) {}
    static Event parse(ObjectMapper json,String value){
        var data=json.readTree(value);
        var event=new Event(UUID.fromString(data.path("eventId").asString()),
                UUID.fromString(data.path("aggregateId").asString()),data.path("sequence").asInt(),data.path("data").path("to").asString(),data.path("traceparent").asText(""));
        if(event.seq()<1 || !data.path("type").asString().equals("payment.status_changed") || data.path("version").asInt()!=1 ||
           !Set.of("RECEIVED","DEBIT_PENDING","CREDIT_PENDING","DEBIT_UNKNOWN","CREDIT_UNKNOWN","REVERSAL_PENDING",
                   "COMPLETED","REVERSED","DECLINED","MANUAL_REVIEW").contains(event.status())) throw new IllegalArgumentException("Invalid event");
        return event;
    }
    @org.springframework.context.annotation.Bean
    static org.springframework.kafka.listener.CommonErrorHandler retryStorageFailures() {
        return new org.springframework.kafka.listener.DefaultErrorHandler(new org.springframework.util.backoff.FixedBackOff(1000,Long.MAX_VALUE));
    }

    @KafkaListener(topics="payments.events.v1",groupId="clearline-notifier-v1")
    @org.springframework.transaction.annotation.Transactional(rollbackFor=Exception.class)
    void consume(org.apache.kafka.clients.consumer.ConsumerRecord<String,String> record) throws Exception {
        Event event;
        try{ event=parse(json,record.value()); }
        catch(RuntimeException invalid){
            int inserted=db.sql("insert into dead_letter(topic,part,offset_id,original,reason) values (?,?,?,?,?) on conflict do nothing")
                .params(record.topic(),record.partition(),record.offset(),Objects.toString(record.value(),""),"INVALID_EVENT").update();
            if(inserted==1) kafka.send("payments.events.v1.dlt",record.key(),record.value()).get(8,java.util.concurrent.TimeUnit.SECONDS);
            return;
        }
        dev.clearline.common.TraceBridge.within("notifier.apply",event.traceparent(),event.payment().toString(),()->{ apply(event);return true; });
    }
    private void apply(Event event){
        int advanced=db.sql("""
                insert into delivery_progress(payment_id,seq) values (?,?) on conflict(payment_id)
                do update set seq=excluded.seq where delivery_progress.seq < excluded.seq
                """).params(event.payment(),event.seq()).update();
        if(advanced==1) db.sql("insert into notification(event_id,payment_id,seq,status) values (?,?,?,?)")
                .params(event.id(),event.payment(),event.seq(),event.status()).update();
    }
    @GetMapping("/internal/v1/notifications/{id}")
    List<Map<String,Object>> list(@PathVariable UUID id) {
        return db.sql("select seq,status from notification where payment_id=? order by seq").param(id).query().listOfRows();
    }
}
