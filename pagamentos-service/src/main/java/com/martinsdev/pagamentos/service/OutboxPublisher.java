package com.martinsdev.pagamentos.service;

import com.martinsdev.pagamentos.model.outbox.OutboxEvent;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

@Service
public class OutboxPublisher {

    // montagem da message para poder enviar ao RabbitMQ. O JSON já está pronto no banco
    private Message montarMensagem(OutboxEvent outboxEvent) {
        Message message = MessageBuilder.withBody(outboxEvent.getPayload().getBytes(StandardCharsets.UTF_8)).build(); // conteúdo da mensagem
        String contentTypeJson = MessageProperties.CONTENT_TYPE_JSON;
        message.getMessageProperties().setContentType(contentTypeJson);

        if (outboxEvent.getTraceparent() != null) {
            message.getMessageProperties().setHeader("traceparent", outboxEvent.getTraceparent());
        }

        return message;
    }
}
