package cn.matharena.matching;

import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import cn.matharena.shared.Api.Failure;

@Component
class QueueIndex {
    private final String prefix;
    private final StringRedisTemplate redis;
    private final DefaultRedisScript<List> script=new DefaultRedisScript<>();

    QueueIndex(StringRedisTemplate redis,@Value("${MA_DATABASE:matharena}") String db) {
        this.redis=redis;
        this.prefix=db.equals("matharena")?"ma:v1:match:":"ma:test:v1:match:";
        script.setLocation(new ClassPathResource("lua/match.lua"));
        script.setResultType(List.class);
    }
    void available() {
        try { redis.hasKey(prefix+"probe"); }
        catch (RuntimeException ex) { throw new Failure(503,"MATCH_PAUSED","排位暂时不可用，可先参加好友赛"); }
    }
    private List<?> run(String pool,String lease,String... args) {
        var keys=List.of(prefix+"wait:"+pool,prefix+"elo:"+pool,prefix+"expiry:"+pool,
            prefix+"users:"+pool,prefix+"tickets:"+pool,prefix+"lease:"+lease);
        return redis.execute(script,keys,(Object[])args);
    }
    void put(Matching.Ticket t) {
        run(t.rule().pool(),"-","put",""+t.id(),""+t.user(),""+t.queued().toEpochMilli(),""+t.elo(),""+t.expires().toEpochMilli());
    }
    void remove(Matching.Ticket t) { run(t.rule().pool(),"-","cancel",""+t.id()); }
    List<Long> pair(String pool,String lease,long now) {
        return run(pool,lease,"pair",lease,""+now).stream().map(v->Long.valueOf(v.toString())).sorted().toList();
    }
}
