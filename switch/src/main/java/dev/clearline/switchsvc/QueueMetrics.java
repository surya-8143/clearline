package dev.clearline.switchsvc;
import io.micrometer.core.instrument.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class QueueMetrics {
    QueueMetrics(JdbcClient db,MeterRegistry metrics) {
        gauge(metrics,db,"clearline.outbox.unpublished","select count(*) from payment_event where published_at is null");
        gauge(metrics,db,"clearline.outbox.oldest.age.seconds","select coalesce(extract(epoch from now()-min(occurred_at)),0) from payment_event where published_at is null");
        gauge(metrics,db,"clearline.payment.inflight","select count(*) from payment where due_at is not null");
        gauge(metrics,db,"clearline.payment.oldest.nonterminal.seconds","select coalesce(extract(epoch from now()-min(created_at)),0) from payment where due_at is not null");
        gauge(metrics,db,"clearline.payment.under.review","select count(*) from payment where status='MANUAL_REVIEW'");
    }
    private static void gauge(MeterRegistry metrics,JdbcClient db,String name,String sql) {
        Gauge.builder(name, db, client -> client.sql(sql).query(Double.class).single()).register(metrics);
    }
}
