package cn.matharena.messaging;

import com.rabbitmq.client.Channel;
import java.io.IOException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="ma.bootstrap-admin",havingValue="false",matchIfMissing=true)
class Worker {
    private final Delivery jobs;
    private final JdbcTemplate db;
    private final PracticeEvents practices;
    Worker(Delivery jobs,JdbcTemplate db,PracticeEvents practices) {
        this.jobs=jobs; this.db=db; this.practices=practices;
    }
    // 两个错峰任务分别领取一条到期事件，SKIP LOCKED 和租约保护并发。每个任务只等待自己的 confirm。
    @Scheduled(fixedDelay=400)
    @Scheduled(fixedDelay=400,initialDelay=200)
    void pump() { jobs.dispatch(); }

    @Scheduled(fixedDelay=5000)
    void overdue() {
        for(long user:db.queryForList("""
            SELECT user_id FROM attempt WHERE closed_at IS NULL AND deadline_at<=UTC_TIMESTAMP(3) LIMIT 64
            """,Long.class))practices.expire(user);
    }
    @RabbitListener(queues="ma.settlement",ackMode="MANUAL",concurrency="2")
    public void receive(Message message,Channel channel) throws IOException {
        var p=message.getMessageProperties();
        String id=p.getMessageId();
        long tag=p.getDeliveryTag();
        if(id==null || !id.matches("[0-9a-f-]{36}")) {channel.basicReject(tag,false);return;}
        try { jobs.consume(id); }
        catch(RuntimeException ex) {
            // 即使记录失败也不能无限热重排。SENT/SENDING 超时后由扫描器再次领取。
            boolean dead;
            try { dead=jobs.failed(id,ex); }
            catch(RuntimeException unavailable) { channel.basicReject(tag,false);return; }
            if(dead) { channel.basicReject(tag,false);return; }
        }
        channel.basicAck(tag,false);
    }
}
