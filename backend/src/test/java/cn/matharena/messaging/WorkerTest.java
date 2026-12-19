package cn.matharena.messaging;

import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkerTest {
    @Test
    void ackLossAfterCommitDoesNotChargeRetryBudget() throws IOException {
        Delivery delivery = mock(Delivery.class);
        Worker worker = new Worker(delivery, null, null);
        Channel channel = mock(Channel.class);
        String id = UUID.randomUUID().toString();
        Message message = MessageBuilder.withBody(new byte[0]).setMessageId(id).build();
        message.getMessageProperties().setDeliveryTag(53L);
        doThrow(new IOException("connection lost")).when(channel).basicAck(53L, false);

        assertThrows(IOException.class, () -> worker.receive(message, channel));
        var order = inOrder(delivery, channel);
        order.verify(delivery).consume(id);
        order.verify(channel).basicAck(53L, false);
        verifyNoMoreInteractions(delivery, channel);
    }
}
