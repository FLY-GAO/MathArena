package cn.matharena.learning;

import cn.matharena.shared.*;
import cn.matharena.bank.Bank;
import cn.matharena.duel.*;
import cn.matharena.identity.Identity.Principal;
import java.time.LocalDate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me")
class LearningController {
    private final Learning learning;
    private final Commands commands;
    private final RoomRepository rooms;
    LearningController(Learning learning,Commands commands,RoomRepository rooms) {
        this.learning=learning; this.commands=commands; this.rooms=rooms;
    }
    @GetMapping("/report")
    Api<?> report(@AuthenticationPrincipal Principal p,@RequestParam String exam,@RequestParam LocalDate from,@RequestParam LocalDate to) {
        return Api.ok(learning.report(p.userId(),exam,from,to));
    }
    @GetMapping("/reviews")
    Api<?> reviews(@AuthenticationPrincipal Principal p,@RequestParam(required=false) String exam,
            @RequestParam(defaultValue="ALL") String status,@RequestParam(defaultValue="false") boolean due,
            @RequestParam(required=false) Long pointId,@RequestParam(defaultValue="0") long cursor,@RequestParam(defaultValue="20") int limit) {
        rooms.checkFree(p.userId());
        return Api.ok(learning.reviews(p.userId(),exam,status,due,pointId,cursor,limit));
    }
    record Mastery(Boolean mastered) {}
    @PutMapping("/reviews/{id}")
    Api<?> mark(@AuthenticationPrincipal Principal p,@PathVariable long id,@RequestBody Mastery form,
                @RequestHeader(value="Idempotency-Key",required=false) String key) {
        if(form.mastered()==null)throw Bank.invalid("请指定掌握状态");
        return commands.runGuarded(p.userId(),key==null?java.util.UUID.randomUUID().toString():key,"mastery/"+id,form,
                ()->rooms.checkFree(p.userId()),()->learning.mark(p.userId(),id,form.mastered()));
    }
    @PostMapping("/recommendations")
    Api<?> suggest(@AuthenticationPrincipal Principal p,@RequestBody Duel.Rule rule,@RequestHeader("Idempotency-Key") String key) {
        return commands.runGuarded(p.userId(),key,"recommend",rule,()->rooms.checkFree(p.userId()),()->learning.suggest(p.userId(),rule));
    }
}
