package cn.matharena.messaging;

import cn.matharena.settlement.Settlement;
import cn.matharena.shared.Commands;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DispatchPolicyTest {
    @Test void onlyBatchWithHeadroomAndConsecutiveWork(){
        Runnable never=()->fail("no waiting");
        assertEquals(1,DispatchPolicy.decide(3,()->0,()->12,never).limit());
        assertEquals(1,DispatchPolicy.decide(4,()->0,()->2,never).limit());
        assertEquals(2,DispatchPolicy.decide(4,()->0,()->3,never).limit());
        assertEquals(1,DispatchPolicy.beforeClaim(null,6).limit());
    }
    @Test void boundedYieldWhenBusy(){
        var n=new AtomicInteger();
        var permit=DispatchPolicy.decide(50,()->4,()->12,n::incrementAndGet);
        assertEquals(5,n.get());
        assertEquals(new DispatchPolicy.Permit(1,5,4,4),permit);
        var waiting=new AtomicInteger(2);
        assertEquals(new DispatchPolicy.Permit(2,2,2,0),
            DispatchPolicy.decide(6,waiting::get,()->6,waiting::decrementAndGet));
    }
    @Test void interruptStopsBeforeBorrow(){
        var manager=mock(PlatformTransactionManager.class);
        var service=new Delivery(mock(JdbcTemplate.class),new TransactionTemplate(manager),
            mock(Settlement.class),mock(RabbitTemplate.class),mock(Commands.class));
        Thread.currentThread().interrupt();
        try {
            service.dispatch();
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {Thread.interrupted();}
        verifyNoInteractions(manager);
    }
    @Test void fourSinglesThenFailedHeadReleasesSecond(){
        var db=mock(JdbcTemplate.class);
        var pool=mock(HikariDataSource.class);
        var stats=mock(HikariPoolMXBean.class);
        when(db.getDataSource()).thenReturn(pool);
        when(pool.getHikariPoolMXBean()).thenReturn(stats);
        when(pool.getMaximumPoolSize()).thenReturn(12);
        var manager=mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        var broker=mock(RabbitTemplate.class);
        var codec=mock(Commands.class);
        when(codec.json(any())).thenReturn("{}");
        var first=event(5);
        var second=event(6);
        var count=new AtomicInteger();
        doAnswer(call->List.of(event(count.incrementAndGet()))).when(db).query(
            contains("LIMIT ?"), ArgumentMatchers.<RowMapper<Delivery.Event>>any(),eq(1));
        doReturn(List.of(first,second)).when(db).query(
            contains("LIMIT ?"), ArgumentMatchers.<RowMapper<Delivery.Event>>any(),eq(2));
        doAnswer(call->{
            Message m=call.getArgument(2);
            if(m.getMessageProperties().getMessageId().equals("id5"))throw new IllegalStateException("offline");
            CorrelationData c=call.getArgument(3);
            c.getFuture().complete(new CorrelationData.Confirm(true,null));
            return null;
        }).when(broker).send(anyString(),anyString(),any(Message.class),any(CorrelationData.class));
        new Delivery(db,new TransactionTemplate(manager),mock(Settlement.class),broker,codec).dispatch();
        assertEquals(4,count.get());
        verify(broker,times(5)).send(anyString(),anyString(),any(Message.class),any(CorrelationData.class));
        verify(db).update(contains("cause_code=?"),eq("RETRY"),eq("BROKER_UNAVAILABLE"),eq(2),eq("id5"),anyString());
        verify(db).update(contains("SET state='PENDING'"),eq("id6"),anyString());
    }
    private Delivery.Event event(int i){
        return new Delivery.Event("id"+i,"PRACTICE_FINISHED",i,"PENDING",null,0,0,Instant.now());
    }
}
