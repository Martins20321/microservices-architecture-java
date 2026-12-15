package com.martinsdev.pagamentos.service;

import com.martinsdev.pagamentos.infra.exception.OutboxSerializationException;
import com.martinsdev.pagamentos.model.enums.StatusOutbox;
import com.martinsdev.pagamentos.model.outbox.OutboxEvent;
import com.martinsdev.pagamentos.repository.OutboxRepository;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapSetter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class OutboxService {

    private final OutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;

    public void gravarEvent(Long pedidoId, String routingKey, Object payload) {
        try {
            OutboxEvent outboxEvent = OutboxEvent.builder()
                    .pedidoId(pedidoId)
                    .routingKey(routingKey)
                    .traceparent(obterTraceparent())
                    .payload(objectMapper.writeValueAsString(payload))
                    .statusOutbox(StatusOutbox.PENDENTE)
                    .dataCriacao(LocalDateTime.now())
                    .build();

            outboxRepository.save(outboxEvent);
        } catch (JacksonException exception) {
            throw new OutboxSerializationException("It was not possible to save the object to the database");
        }
    }

    private String obterTraceparent() {
        Map<String, String> carrier = new HashMap<>();
        TextMapSetter<Map<String, String>> setter = (mapa, key, value) -> mapa.put(key, value);

        GlobalOpenTelemetry.get()
                .getPropagators()
                .getTextMapPropagator()
                .inject(Context.current(), carrier, setter);

        return carrier.get("traceparent");
    }
}
