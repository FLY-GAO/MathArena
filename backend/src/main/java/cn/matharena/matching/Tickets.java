package cn.matharena.matching;

import cn.matharena.duel.Duel.Rule;
import cn.matharena.shared.*;
import cn.matharena.identity.Identity.Principal;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

@RestController
@RequestMapping("/api/v1/tickets")
class Tickets {
    private final Matching matching;
    private final Commands commands;
    private final QueueIndex queue;
    Tickets(Matching matching,Commands commands,QueueIndex queue) {
        this.matching=matching; this.commands=commands; this.queue=queue;
    }
    @PostMapping
    Api<?> create(@AuthenticationPrincipal Principal p,@RequestHeader("Idempotency-Key") String key,@RequestBody Rule rule) {
        queue.available();
        return commands.run(p.userId(),key,"ticket",rule,()->matching.enqueue(p.userId(),rule));
    }
    @GetMapping("/{id}")
    Api<?> status(@AuthenticationPrincipal Principal p,@PathVariable long id) {
        return Api.ok(matching.status(p.userId(),id));
    }
    @DeleteMapping("/{id}")
    Api<?> cancel(@AuthenticationPrincipal Principal p,@PathVariable long id,
                  @RequestHeader(name="Idempotency-Key",required=false) String key) {
        var result=commands.run(p.userId(),key==null?"cancel-ticket-id-"+id:key,"cancel/"+id,id,()->matching.cancel(p.userId(),id));
        matching.clean(p.userId(),id);
        return result;
    }
}
