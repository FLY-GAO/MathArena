package cn.matharena.messaging;

import cn.matharena.identity.Identity.Principal;
import cn.matharena.shared.*;
import cn.matharena.bank.Bank;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

@RestController
@RequestMapping("/api/v1/admin/failures")
class Failures {
    private final JdbcTemplate db;
    private final Commands commands;
    Failures(JdbcTemplate db,Commands commands){this.db=db;this.commands=commands;}
    record Reason(String reason) {}
    record Failed(String eventId,String consumer,String causeCode,int failures,Instant lastFailedAt) {}
    record Page(List<Failed> items,String nextCursor) {}

    @GetMapping
    Api<?> list(@RequestParam(defaultValue="") String cursor,@RequestParam(defaultValue="20") int limit) {
        if (limit<1||limit>100)throw Bank.invalid("分页超限");
        var rows=db.query("SELECT * FROM failed_delivery WHERE event_id>? ORDER BY event_id LIMIT ?",
            (r,i)->new Failed(r.getString("event_id"),"ma.settlement",r.getString("cause_code"),r.getInt("failures"),
                r.getTimestamp("failed_at").toInstant()),cursor,limit+1);
        return Api.ok(new Page(rows.stream().limit(limit).toList(),rows.size()>limit?rows.get(limit-1).eventId():null));
    }
    @PostMapping("/{id}/replay")
    Api<?> replay(@AuthenticationPrincipal Principal p,@PathVariable String id,@RequestBody Reason reason,
                  @RequestHeader("Idempotency-Key") String key) {
        if(reason.reason()==null||reason.reason().isBlank()||reason.reason().length()>255)throw Bank.invalid("请填写重放原因");
        return commands.run(p.userId(),key,"replay/"+id,reason,()->{
            if(db.update("""
                UPDATE outbox_event SET state='RETRY',sends=0,failures=0,next_at=UTC_TIMESTAMP(3),lease=NULL
                WHERE event_id=? AND state='DEAD' AND NOT EXISTS(SELECT 1 FROM consumed_event WHERE event_id=?)
                """,id,id)!=1)throw Bank.conflict();
            db.update("DELETE FROM failed_delivery WHERE event_id=?",id);
            db.update("INSERT INTO replay_audit(event_id,actor_id,reason) VALUES(?,?,?)",id,p.userId(),reason.reason());
            return Map.of("accepted",true);
        });
    }
}
