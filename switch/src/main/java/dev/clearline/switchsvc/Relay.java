package dev.clearline.switchsvc;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class Relay {
    static final String TOPIC="payments.events.v1";
    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final KafkaTemplate<String,String> kafka;
    Relay(JdbcClient db,TransactionTemplate tx,KafkaTemplate<String,String> kafka) {
        this.db=db; this.tx=tx; this.kafka=kafka;
    }
    record Event(UUID eventId,UUID paymentId,String payload,String traceparent) {}

    @Scheduled(fixedDelay=250, scheduler="relayScheduler")
    void publish() {
        tx.executeWithoutResult(ignore -> {
            if(!db.sql("select pg_try_advisory_xact_lock(197614)").query(Boolean.class).single()) return;
            var batch=db.sql("""
                    select e.event_id,e.payment_id,jsonb_build_object('eventId',e.event_id,'aggregateId',e.payment_id,
                      'type','payment.status_changed','version',1,'traceparent',p.traceparent,'sequence',e.seq,'occurredAt',e.occurred_at,
                      'data',jsonb_build_object('from',e.from_status,'to',e.to_status,'amountMinor',p.amount_minor,
                      'currency',p.currency,'payerBank',p.payer_bank,'payeeBank',p.payee_bank))::text as payload,p.traceparent
                    from payment_event e join payment p on p.id=e.payment_id where e.published_at is null
                    order by e.payment_id,e.seq limit 32
                    """).query(Event.class).list();
            for(Event event:batch) {
                try {
                    dev.clearline.common.TraceBridge.within("outbox.publish",event.traceparent(),event.paymentId().toString(),
                            () -> kafka.send(TOPIC,event.paymentId().toString(),event.payload())).get(8,TimeUnit.SECONDS);
                } catch(InterruptedException e) {
                    Thread.currentThread().interrupt(); return;
                } catch(java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException |
                        org.apache.kafka.common.KafkaException | org.springframework.kafka.KafkaException e) {
                    return; // Keep this event pending and retry the remaining sequence on the next poll.
                }
                db.sql("update payment_event set published_at=now() where event_id=?").param(event.eventId()).update();
            }
        });
    }
}
