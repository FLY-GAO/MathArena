package cn.matharena.bank;

import cn.matharena.shared.Commands;
import com.github.benmanes.caffeine.cache.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import static cn.matharena.bank.Bank.*;

@Component
public class PaperCache {
    private static final DefaultRedisScript<Long> UNLOCK = new DefaultRedisScript<>(
            "if redis.call('get',KEYS[1])==ARGV[1] then return redis.call('del',KEYS[1]) end return 0",Long.class);
    private final Cache<String,Paper> local = Caffeine.newBuilder().maximumSize(3000)
            .expireAfterWrite(Duration.ofMinutes(5)).recordStats().build();
    // 只为重复的不存在题号短暂记空。正向查询仍核验发布指针和用户收藏。
    private final Cache<Long,Boolean> absent = Caffeine.newBuilder().maximumSize(1024)
            .expireAfterWrite(Duration.ofSeconds(10)).build();
    private final Object directoryLock = new Object();
    private volatile long generation;
    private final StringRedisTemplate redis;
    private final BankRepository db;
    private final Commands codec;
    private final Semaphore rebuilds = new Semaphore(8);
    private final java.util.concurrent.atomic.LongAdder redisHits = new java.util.concurrent.atomic.LongAdder();
    private final String prefix;
    private volatile long retryAfter;

    PaperCache(StringRedisTemplate redis, BankRepository db, Commands codec,
               @org.springframework.beans.factory.annotation.Value("${MA_DATABASE:matharena}") String database) {
        this.redis = redis;
        this.db = db;
        this.codec = codec;
        prefix = database.equals("matharena") ? "ma:v1:bank:" : "ma:test:v1:bank:";
    }

    // 当前发布指针和用户收藏始终查库。不可变版本使旧缓存无法覆盖新题，也可供历史练习回放。
    public Paper get(String id) {
        return local.get(id,this::load);
    }

    Ref detail(long user, long question) {
        if (question<=0 || absent.getIfPresent(question)!=null) throw Bank.missing();
        long observed=generation;
        var rows=db.select(user,null,false,List.of(question),0,1,false,false);
        if (!rows.isEmpty()) return rows.get(0);
        // 不持锁查库。期间若发生发布或启用，旧查询不能再回填空结果。
        synchronized (directoryLock) {
            if (generation==observed) absent.put(question,true);
        }
        throw Bank.missing();
    }

    void catalogChanged() {
        synchronized (directoryLock) {
            generation++;
            absent.invalidateAll();
        }
    }

    private void cooldown() { retryAfter = System.currentTimeMillis()+10000; }

    private Paper load(String id) {
        String key = prefix+"public:"+id;
        String lock = prefix+"lock:"+id;
        String owner = UUID.randomUUID().toString();
        boolean held = false;
        if (System.currentTimeMillis() >= retryAfter) {
            try {
                String value = redis.opsForValue().get(key);
                if (value == null) {
                    held = Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lock,owner,Duration.ofSeconds(5)));
                    if (!held) java.util.concurrent.locks.LockSupport.parkNanos(20_000_000);
                    value = redis.opsForValue().get(key);
                }
                if (value != null) {
                    Paper paper = codec.read(value,Paper.class);
                    if (id.equals(paper.versionId())) {
                        redisHits.increment();
                        if (held) release(lock,owner);
                        return paper;
                    }
                }
            } catch (RuntimeException unavailable) { cooldown(); }
        }
        try {
            if (!rebuilds.tryAcquire()) throw new cn.matharena.shared.Api.Failure(503,"BUSY","题库繁忙，请稍后重试");
            Paper paper;
            try { paper = db.load(id); }
            finally { rebuilds.release(); }
            if (held) {
                try { redis.opsForValue().set(key,codec.json(paper),Duration.ofSeconds(1800+ThreadLocalRandom.current().nextInt(301))); }
                catch (RuntimeException unavailable) { cooldown(); }
            }
            return paper;
        } finally {
            if (held) release(lock,owner);
        }
    }

    private void release(String lock, String owner) {
        try { redis.execute(UNLOCK,List.of(lock),owner); }
        catch (RuntimeException unavailable) { cooldown(); }
    }

    Map<String,Long> stats() {
        return Map.of("localHits",local.stats().hitCount(),"localMisses",local.stats().missCount(),
                "redisHits",redisHits.sum());
    }
}
