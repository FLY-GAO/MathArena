package cn.matharena.identity;

import cn.matharena.shared.Api.Failure;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class Tokens {
    static final long REFRESH_SECONDS = 7 * 86400;
    final long accessSeconds;
    private final SecretKey key;
    private final Clock clock;
    private final JwtParser accessParser;
    private final JwtParser refreshParser;

    Tokens(@Value("${ma.signing-key}") String secret, @Value("${ma.access-seconds}") long seconds, Clock clock) {
        key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        if (seconds <= 0 || seconds >= REFRESH_SECONDS) throw new IllegalArgumentException("Invalid access lifetime");
        this.accessSeconds = seconds;
        this.clock = clock;
        accessParser = parser("access");
        refreshParser = parser("refresh");
    }

    // 复用构建完成的解析器，时钟仍逐次读取。验签与在线会话复核不缓存。
    private JwtParser parser(String type) {
        return Jwts.parser().clock(() -> Date.from(clock.instant())).verifyWith(key)
                .requireIssuer("matharena").requireAudience("ma-web").require("type", type).build();
    }

    String sign(long user, String sid, String type, Instant until) {
        return Jwts.builder().issuer("matharena").subject(Long.toString(user))
                .audience().add("ma-web").and().id(UUID.randomUUID().toString())
                .claim("sid", sid).claim("type", type)
                .issuedAt(Date.from(clock.instant())).expiration(Date.from(until))
                .signWith(key).compact();
    }

    record Session(long user, String id) {}

    Session read(String value, String type) {
        try {
            JwtParser parser = switch (type) {
                case "access" -> accessParser;
                case "refresh" -> refreshParser;
                default -> throw revoked();
            };
            Claims claims = parser.parseSignedClaims(value).getPayload();
            if (claims.getExpiration() == null || claims.getId() == null) throw revoked();
            return new Session(Long.parseLong(claims.getSubject()), claims.get("sid", String.class));
        } catch (ExpiredJwtException ex) {
            if ("access".equals(type)) throw new Failure(401, "ACCESS_EXPIRED", "登录凭据已过期");
            throw revoked();
        } catch (JwtException | IllegalArgumentException ex) {
            throw revoked();
        }
    }

    static Failure revoked() {
        return new Failure(401, "SESSION_REVOKED", "会话已失效，请重新登录");
    }
}
