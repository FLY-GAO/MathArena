package cn.matharena.messaging;

import cn.matharena.settlement.Settlement;
import cn.matharena.shared.*;
import java.util.*;
import java.time.*;
import java.util.concurrent.TimeUnit;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class Delivery {
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(Delivery.class);
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final Settlement settlement;
    private final RabbitTemplate broker;
    private final Commands codec;
    public Delivery(JdbcTemplate db,TransactionTemplate tx,Settlement settlement,RabbitTemplate broker,Commands codec) {
        this.db=db; this.tx=tx; this.settlement=settlement; this.broker=broker; this.codec=codec;
    }
    record Event(String id,String type,long attempt,String state,String lease,int sends,int failures,Instant created) {}
    private static final org.springframework.jdbc.core.RowMapper<Event> EVENT=(r,i)->new Event(r.getString("event_id"),r.getString("event_type"),
            r.getLong("attempt_id"),r.getString("state"),r.getString("lease"),r.getInt("sends"),r.getInt("failures"),
            r.getTimestamp("created_at").toInstant());
    private Event lock(String id) {
        return db.query("SELECT * FROM outbox_event WHERE event_id=? FOR UPDATE",EVENT,id).stream().findFirst().orElse(null);
    }
    private Event claim() {
        var due=db.query("""
            SELECT * FROM outbox_event WHERE state IN ('PENDING','RETRY','SENDING','SENT')
            AND next_at<=UTC_TIMESTAMP(3) ORDER BY next_at LIMIT 1 FOR UPDATE SKIP LOCKED
            """,EVENT);
        if(due.isEmpty())return null;
        Event e=due.get(0);
        if(e.sends()>=16) {
            dead(e,"DELIVERY_EXHAUSTED",e.sends());
            return null;
        }
        String lease=UUID.randomUUID().toString();
        db.update("""
            UPDATE outbox_event SET lease=?,sends=sends+1,state='SENDING',next_at=UTC_TIMESTAMP(3)+INTERVAL 20 SECOND
            WHERE event_id=?
            """,lease,e.id());
        return new Event(e.id(),e.type(),e.attempt(),"SENDING",lease,e.sends()+1,e.failures(),e.created());
    }
    public void dispatch() {
        // 有积压时继续单条领取，避免每 32 条强制空等。限时只控制新领取，不中断在途确认。
        long start=System.nanoTime();
        for(int i=0;i<192 && System.nanoTime()-start<TimeUnit.SECONDS.toNanos(3);i++) {
            Event e=tx.execute(s->claim());
            if(e==null)return;
            String failure=null;
            try {
                var correlation=new CorrelationData(e.lease());
                var data=Map.of("eventId",e.id(),"schemaVersion",1,"type",e.type(),"attemptId",""+e.attempt(),
                        "occurredAt",e.created(),"traceId",Api.trace());
                var message=MessageBuilder.withBody(codec.json(data).getBytes(java.nio.charset.StandardCharsets.UTF_8))
                        .setMessageId(e.id()).setContentType("application/json")
                        .setDeliveryMode(MessageDeliveryMode.PERSISTENT).build();
                broker.send("ma.events","attempt.closed.v1",message,correlation);
                var confirm=correlation.getFuture().get(4,TimeUnit.SECONDS);
                if(correlation.getReturned()!=null)failure="UNROUTABLE";
                else if(!confirm.isAck())failure="NACK";
            } catch(Exception ex) {
                if(ex instanceof InterruptedException)Thread.currentThread().interrupt();
                failure="BROKER_UNAVAILABLE";
            }
            // 消费可能比 publisher confirm 更早提交，绝不能覆盖 DONE 或下一次租约。
            int seconds=failure==null?30:Math.min(60,1<<Math.min(6,e.sends()));
            db.update("""
                UPDATE outbox_event SET state=?,cause_code=?,next_at=TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(3))
                WHERE event_id=? AND lease=? AND state='SENDING'
                """,failure==null?"SENT":"RETRY",failure,seconds,e.id(),e.lease());
            if(failure!=null)return;
        }
    }
    public void consume(String id) {
        tx.executeWithoutResult(status->{
            Event e=lock(id);
            if(e==null || "DEAD".equals(e.state()) || "DONE".equals(e.state())) return;
            db.update("INSERT INTO consumed_event(consumer_name,event_id) VALUES('ma.settlement',?)",id);
            settlement.apply(e.type(),e.attempt());
            db.update("UPDATE outbox_event SET state='DONE',completed_at=UTC_TIMESTAMP(3),cause_code=NULL WHERE event_id=?",id);
        });
    }
    // 原消费事务已回滚。失败计数和下次投递时间另开事务持久化，再确认或拒收本次消息。
    public boolean failed(String id,RuntimeException ex) {
        return Boolean.TRUE.equals(tx.execute(s->{
            Event e=lock(id);
            if(e==null || "DONE".equals(e.state()))return false;
            if("DEAD".equals(e.state()))return true;
            int n=e.failures()+1;
            String cause=ex.getClass().getSimpleName();
            if(n>=4) { dead(e,cause,n); return true; }
            db.update("""
                UPDATE outbox_event SET state='RETRY',failures=?,cause_code=?,next_at=TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(3))
                WHERE event_id=?
                """,n,cause,1<<n,id);
            return false;
        }));
    }
    private void dead(Event e,String cause,int n) {
        db.update("UPDATE outbox_event SET state='DEAD',cause_code=?,failures=? WHERE event_id=?",cause,n,e.id());
        db.update("INSERT INTO failed_delivery(event_id,cause_code,failures) VALUES(?,?,?)",e.id(),cause,n);
        log.error("Settlement requires review event={} cause={}",e.id(),cause);
    }
}
