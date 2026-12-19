package cn.matharena.messaging;

import org.springframework.amqp.core.*;
import org.springframework.context.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Configuration
@ConditionalOnProperty(name="ma.bootstrap-admin",havingValue="false",matchIfMissing=true)
class Queues {
    @Bean Declarables settlementQueues() {
        var events=new DirectExchange("ma.events");
        var dead=new DirectExchange("ma.dlx");
        var main=QueueBuilder.durable("ma.settlement").deadLetterExchange(dead.getName()).deadLetterRoutingKey("failed").build();
        var failures=QueueBuilder.durable("ma.dead").build();
        return new Declarables(events,dead,main,failures,
                BindingBuilder.bind(main).to(events).with("attempt.closed.v1"),
                BindingBuilder.bind(failures).to(dead).with("failed"));
    }
}
