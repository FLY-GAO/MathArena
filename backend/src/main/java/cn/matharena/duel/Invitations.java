package cn.matharena.duel;

import cn.matharena.shared.*;
import cn.matharena.identity.Identity.Principal;
import com.github.benmanes.caffeine.cache.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

@RestController
@RequestMapping("/api/v1")
class Invitations {
    private final RoomService service;
    private final RoomRepository rooms;
    private final RoomViews views;
    private final Commands commands;
    private final Cache<Long,AtomicInteger> attempts=Caffeine.newBuilder().maximumSize(10000)
            .expireAfterWrite(java.time.Duration.ofMinutes(1)).build();

    Invitations(RoomService service,RoomRepository rooms,RoomViews views,Commands commands) {
        this.service=service; this.rooms=rooms; this.views=views; this.commands=commands;
    }
    @GetMapping("/duels/recent")
    Api<?> recent(@AuthenticationPrincipal Principal p) { return Api.ok(views.recent(p.userId())); }

    @PostMapping("/invitations")
    Api<?> invite(@AuthenticationPrincipal Principal p,@RequestHeader("Idempotency-Key") String key,@RequestBody Duel.Rule rule) {
        Object data=commands.run(p.userId(),key,"invite",rule,()->{
            rooms.available(p.userId());
            rooms.paper(rule,false);
            long id=service.create(rule,p.userId(),null,null,code(p,key));
            return Map.of("attemptId",Long.toString(id),"expiresAt",rooms.find(id,false).due());
        }).data();
        return withCode(data,code(p,key));
    }
    @org.springframework.beans.factory.annotation.Value("${ma.signing-key}") private String secret;
    private String code(Principal p,String key) {
        try {
            var mac=javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(secret.getBytes(java.nio.charset.StandardCharsets.UTF_8),"HmacSHA256"));
            byte[] input=("invitation/"+p.userId()+"/"+key).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            return java.util.HexFormat.of().formatHex(mac.doFinal(input),0,10);
        } catch (java.security.GeneralSecurityException ex) { throw new IllegalStateException(ex); }
    }
    private Api<?> withCode(Object data,String code) {
        var node=commands.read(commands.json(data),com.fasterxml.jackson.databind.node.ObjectNode.class);
        node.put("code",code);
        return Api.ok(node);
    }
    record Join(String code) {}
    @PostMapping("/invitations/join")
    Api<?> join(@AuthenticationPrincipal Principal p,@RequestHeader("Idempotency-Key") String key,@RequestBody Join form) {
        if (attempts.get(p.userId(),u->new AtomicInteger()).incrementAndGet()>20)
            throw new Api.Failure(429,"RATE_LIMIT","尝试次数较多，请稍后再试");
        return commands.run(p.userId(),key,"join",form,()->service.join(p.userId(),form.code()));
    }
    @DeleteMapping("/invitations/{id}")
    Api<?> cancel(@AuthenticationPrincipal Principal p,@RequestHeader("Idempotency-Key") String key,@PathVariable long id) {
        return commands.run(p.userId(),key,"withdraw/"+id,id,()->service.withdraw(p.userId(),id));
    }
}
