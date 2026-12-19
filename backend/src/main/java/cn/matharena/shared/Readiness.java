package cn.matharena.shared;

import java.util.Map;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
class Readiness {
    private final JdbcTemplate db;
    private final RabbitTemplate rabbit;
    private final StringRedisTemplate redis;

    Readiness(JdbcTemplate db, RabbitTemplate rabbit, StringRedisTemplate redis) {
        this.db = db;
        this.rabbit = rabbit;
        this.redis = redis;
    }

    @GetMapping("/health/ready")
    Map<String, String> ready() {
        db.queryForObject("SELECT 1", Integer.class);
        String cache = "DOWN";
        String broker = "DOWN";
        try {
            var pong = redis.execute((org.springframework.data.redis.core.RedisCallback<String>) c -> c.ping());
            if ("PONG".equals(pong)) cache = "UP";
        } catch (RuntimeException ignored) { /* 身份服务允许缓存降级 */ }
        try {
            if (Boolean.TRUE.equals(rabbit.execute(channel -> channel.isOpen()))) broker = "UP";
        } catch (RuntimeException ignored) { /* 展示降级状态，避免依赖不可用时误报认证失败 */ }
        return Map.of("status", "READY", "mysql", "UP", "redis", cache, "rabbit", broker);
    }
}
