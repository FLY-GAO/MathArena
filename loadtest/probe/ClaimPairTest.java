package cn.matharena.messaging;

import cn.matharena.settlement.Settlement;
import cn.matharena.shared.Commands;
import java.time.Instant;
import java.util.List;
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
import static org.mockito.Mockito.*;

class ClaimPairTest {
    @Test void failedFirstSendReleasesUnusedSecond() {
        var db=mock(JdbcTemplate.class);
        var manager=mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        var broker=mock(RabbitTemplate.class);
        var codec=mock(Commands.class);
        when(codec.json(any())).thenReturn("{}");
        var first=new Delivery.Event("first","PRACTICE_FINISHED",1,"PENDING",null,0,0,Instant.now());
        var second=new Delivery.Event("second","PRACTICE_FINISHED",2,"PENDING",null,0,0,Instant.now());
        doReturn(List.of(first,second)).when(db).query(contains("LIMIT 2"),
            ArgumentMatchers.<RowMapper<Delivery.Event>>any());
        doThrow(new IllegalStateException("offline")).when(broker).send(
            eq("ma.events"),eq("attempt.closed.v1"),any(Message.class),any(CorrelationData.class));
        new Delivery(db,new TransactionTemplate(manager),mock(Settlement.class),broker,codec).dispatch();
        verify(broker,times(1)).send(anyString(),anyString(),any(Message.class),any(CorrelationData.class));
        verify(db).update(contains("cause_code=?"),eq("RETRY"),eq("BROKER_UNAVAILABLE"),eq(2),eq("first"),anyString());
        verify(db).update(contains("SET state='PENDING'"),eq("second"),anyString());
    }
}
