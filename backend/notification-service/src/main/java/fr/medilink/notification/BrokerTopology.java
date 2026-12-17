package fr.medilink.notification;

import fr.medilink.core.EventEnvelope;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class BrokerTopology {
    static final String APPOINTMENTS = "medilink.notifications.appointments";
    static final String DEAD = "medilink.notifications.dead";
    static final String AUDIT = "medilink.audit.events";

    @Bean
    Declarables queues() {
        var exchange = new TopicExchange(EventEnvelope.EXCHANGE, true, false);
        var dlx = new TopicExchange(EventEnvelope.DLX, true, false);
        var appointments = QueueBuilder.durable(APPOINTMENTS).deadLetterExchange(EventEnvelope.DLX)
                .deadLetterRoutingKey(DEAD).build();
        var dead = QueueBuilder.durable(DEAD).build();
        var auditStream = QueueBuilder.durable(AUDIT).ttl(604_800_000).maxLength(100_000).build();
        return new Declarables(exchange, dlx, appointments, dead, auditStream,
                BindingBuilder.bind(appointments).to(exchange).with(EventEnvelope.BOOKED),
                BindingBuilder.bind(appointments).to(exchange).with(EventEnvelope.CONFIRMED),
                BindingBuilder.bind(appointments).to(exchange).with(EventEnvelope.CANCELLED),
                BindingBuilder.bind(appointments).to(exchange).with(EventEnvelope.COMPLETED),
                BindingBuilder.bind(dead).to(dlx).with(DEAD),
                BindingBuilder.bind(auditStream).to(exchange).with(EventEnvelope.RECORD_ACCESSED));
    }
}
