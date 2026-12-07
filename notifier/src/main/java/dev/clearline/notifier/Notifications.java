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
    Notifications(JdbcClient db,ObjectMapper json) { this.db=db; this.json=json; }

    @KafkaListener(topics="payments.events.v1",groupId="clearline-notifier-v1")
    void consume(String value) {
        var event=json.readTree(value);
        db.sql("insert into notification(event_id,payment_id,seq,status) values (?,?,?,?) on conflict (event_id) do nothing")
                .params(UUID.fromString(event.path("eventId").asString()),UUID.fromString(event.path("aggregateId").asString()),
                        event.path("sequence").asInt(),event.path("data").path("to").asString()).update();
    }
    @GetMapping("/internal/v1/notifications/{id}")
    List<Map<String,Object>> list(@PathVariable UUID id) {
        return db.sql("select seq,status from notification where payment_id=? order by seq").param(id).query().listOfRows();
    }
}
