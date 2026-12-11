package dev.clearline.notifier;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@RestController
class DeadLetters {
    final JdbcClient db;
    final KafkaTemplate<String,String> kafka;
    final ObjectMapper json;
    DeadLetters(JdbcClient db,KafkaTemplate<String,String> kafka,ObjectMapper json){this.db=db;this.kafka=kafka;this.json=json;}
    @GetMapping("/admin/v1/dead-letters")
    List<Map<String,Object>> list(){return db.sql("select id,topic,part,offset_id,reason,replayed_at from dead_letter order by offset_id desc limit 200").query().listOfRows();}
    @PostMapping("/admin/v1/dead-letters/{id}/replay")
    @Transactional
    void replay(@PathVariable UUID id,@RequestBody String corrected,HttpServletRequest request) throws Exception {
        var rows=db.sql("select replayed_at from dead_letter where id=? for update").param(id).query().listOfRows();
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if(rows.getFirst().get("replayed_at")!=null) return;
        String key;
        try{key=Notifications.parse(json,corrected).payment().toString();}
        catch(RuntimeException ex){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid payment event");}
        kafka.send("payments.events.v1",key,corrected).get(8,java.util.concurrent.TimeUnit.SECONDS);
        db.sql("update dead_letter set replayed_by=?,replayed_at=now() where id=?").params(request.getAttribute("actor"),id).update();
    }
}
