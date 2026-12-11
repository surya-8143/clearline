import java.sql.DriverManager;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;

/** Exercise the release's invalid-event quarantine with one local schema fixture. */
class DeadLetterProbe {
    public static void main(String[] args) throws Exception {
        String server = System.getenv("KAFKA_ADDRESS");
        if (!server.startsWith("127.0.0.1:")) throw new IllegalStateException("Expected local broker");
        var settings = new Properties();
        settings.put("bootstrap.servers",server);
        settings.put("acks","all");
        try (var producer = new KafkaProducer<String,String>(settings,new StringSerializer(),new StringSerializer())) {
            String key = UUID.randomUUID().toString();
            producer.send(new ProducerRecord<>("payments.events.v1",key,"{}")).get();
        }
        try (var db = DriverManager.getConnection("jdbc:postgresql://127.0.0.1:"+System.getenv("PGPORT")+"/switch_db",
                "switch_db_app",System.getenv("PASSWORD_switch_db"));
             var query = db.createStatement(); var rows = query.executeQuery("""
               select jsonb_build_object('eventId',e.event_id,'aggregateId',e.payment_id,
                  'sequence',e.seq,'type','payment.status_changed','version',1,'occurredAt',e.occurred_at,
                  'data',jsonb_build_object('from',e.from_status,'to',e.to_status,'amountMinor',p.amount_minor,
                   'currency',p.currency,'payerBank',p.payer_bank,'payeeBank',p.payee_bank))::text
               from payment_event e join payment p on p.id=e.payment_id where e.published_at is not null
               order by e.occurred_at limit 1
             """)) {
            if (!rows.next()) throw new IllegalStateException("Expected published payment");
            System.out.println(rows.getString(1));
        }
    }
}
