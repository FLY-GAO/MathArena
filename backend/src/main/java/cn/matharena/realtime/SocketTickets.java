package cn.matharena.realtime;

import cn.matharena.shared.Api;
import cn.matharena.identity.Identity.*;
import cn.matharena.identity.IdentityMapper;
import java.time.*;
import java.util.*;
import com.github.benmanes.caffeine.cache.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

@RestController
public class SocketTickets {
    private final Cache<String,Principal> tickets=Caffeine.newBuilder().maximumSize(10000)
            .expireAfterWrite(Duration.ofSeconds(30)).build();
    private final IdentityMapper sessions;
    SocketTickets(IdentityMapper sessions) { this.sessions=sessions; }
    @PostMapping("/api/v1/ws-tickets")
    Api<?> issue(@AuthenticationPrincipal Principal p) {
        String ticket=UUID.randomUUID().toString();
        tickets.put(ticket,p);
        return Api.ok(Map.of("ticket",ticket,"expiresAt",Instant.now().plusSeconds(30)));
    }
    Principal consume(String ticket) {
        Principal p=tickets.asMap().remove(ticket);
        verify(p);
        return p;
    }
    void verify(Principal p) {
        if (p==null || sessions.active(p.sessionId(),p.userId())!=Role.STUDENT)
            throw new Api.Failure(401,"SESSION_REVOKED","请重新获取连接票据");
    }
}
