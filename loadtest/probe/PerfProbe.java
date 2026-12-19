package cn.matharena.bank;

import com.zaxxer.hikari.HikariDataSource;
import java.lang.management.ManagementFactory;
import java.util.concurrent.*;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import com.zaxxer.hikari.metrics.IMetricsTracker;
import java.util.concurrent.atomic.LongAdder;
import java.lang.reflect.*;
import cn.matharena.identity.IdentityMapper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

// 仅压测镜像编译。独立采样线程，不对外暴露管理接口。
@Component
final class PerfProbe {
    private final ScheduledExecutorService sampler=Executors.newSingleThreadScheduledExecutor();
    private final com.sun.management.OperatingSystemMXBean os=
        (com.sun.management.OperatingSystemMXBean)ManagementFactory.getOperatingSystemMXBean();
    private final HikariDataSource pool;
    private final PaperCache cache;
    private final RabbitTemplate mq;
    private final JdbcTemplate db;
    PerfProbe(HikariDataSource pool, PaperCache cache, RabbitTemplate mq, JdbcTemplate db) {
        this.pool=pool; this.cache=cache; this.mq=mq; this.db=db;
    }
    @PostConstruct void start() {
        sampler.scheduleWithFixedDelay(this::sample,4_000,200,TimeUnit.MILLISECONDS);
        if("true".equals(System.getenv("MA_DEEP"))) {
            var usage=new Usage();
            pool.setMetricsTrackerFactory((name,stats)->usage);
            sampler.scheduleAtFixedRate(()->usage.report(pool),1000,50,TimeUnit.MILLISECONDS);
        }
    }
    @PreDestroy void close() { sampler.shutdownNow(); }
    private void sample() {
        try {
            var p=pool.getHikariPoolMXBean();
            int busy=p.getActiveConnections(), wait=p.getThreadsAwaitingConnection();
            int ready=mq.execute(ch->ch.queueDeclarePassive("ma.settlement").getMessageCount());
            int pending=db.queryForObject("SELECT COUNT(*) FROM outbox_event WHERE state<>'DONE'",Integer.class);
            var c=cache.stats();
            System.out.printf("PERF,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d%n",
                System.currentTimeMillis(),os.getProcessCpuTime(),ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed(),
                busy,wait,p.getTotalConnections(),ready,pending,c.get("localHits"),c.get("localMisses"),c.get("redisHits"));
        } catch(Exception e) { System.out.println("PERF_ERROR "+e.getClass().getSimpleName()); }
    }
}

final class Usage implements IMetricsTracker {
    private final LongAdder requests=new LongAdder(),waitNs=new LongAdder(),heldMs=new LongAdder();
    public void recordConnectionAcquiredNanos(long ns) { requests.increment();waitNs.add(ns); }
    public void recordConnectionUsageMillis(long ms) { heldMs.add(ms); }
    void report(HikariDataSource ds) {
        var pool=ds.getHikariPoolMXBean();
        long gc=ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(g->g.getCollectionTime()).sum();
        System.out.println("POOL,"+System.currentTimeMillis()+","+pool.getActiveConnections()+","+
                pool.getThreadsAwaitingConnection()+","+requests.sum()+","+waitNs.sum()+","+heldMs.sum()+","+gc);
    }
}

// 只记录方法名、结束时刻和耗时。禁止记录入参、返回值及个人标识。
@Component
@ConditionalOnProperty(name="ma.deep",havingValue="true")
class LoginProbe implements BeanPostProcessor {
    public Object postProcessAfterInitialization(Object bean,String name) {
        Class<?> type=bean instanceof PasswordEncoder?PasswordEncoder.class:
                bean instanceof IdentityMapper?IdentityMapper.class:null;
        if(type==null)return bean;
        return Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(proxy,m,args)->{
            boolean trace=switch(m.getName()){case "byLogin","matches","session" -> true; default -> false;};
            long start=System.nanoTime();
            try {return m.invoke(bean,args);}
            catch(InvocationTargetException error){throw error.getCause();}
            finally {
                if(trace)System.out.println("LOGIN,"+System.currentTimeMillis()+","+m.getName()+","+(System.nanoTime()-start));
            }
        });
    }
}
