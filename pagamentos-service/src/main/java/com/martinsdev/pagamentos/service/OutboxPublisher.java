package com.martinsdev.pagamentos.service;

import com.martinsdev.pagamentos.model.enums.StatusOutbox;
import com.martinsdev.pagamentos.model.outbox.OutboxEvent;
import com.martinsdev.pagamentos.repository.OutboxRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
@RequiredArgsConstructor
@Slf4j
public class OutboxPublisher {

    private final OutboxRepository outboxRepository;
    private final RabbitTemplate rabbitTemplate;
    private static final Duration TEMPO_MAXIMO = Duration.ofHours(1);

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

    // ler os pendentes, publicar e esperar o Publisher Confirms.
    @Scheduled(fixedDelay = 3000)
    public void publicar() throws InterruptedException {
        List<OutboxEvent> eventosPendentes = buscarEventosPendentes();

        Set<Long> eventosPedidosFalhados = new HashSet<>();

        for (OutboxEvent event : eventosPendentes) {

            if (eventosPedidosFalhados.contains(event.getPedidoId())) { // verifica se pedido já falhou
                continue;
            } else {
                boolean publishConfirm = publicarEvento(event);
                if (!publishConfirm) {
                    eventosPedidosFalhados.add(event.getPedidoId());
                }
            }
        }
    }

    private List<OutboxEvent> buscarEventosPendentes() {
        return outboxRepository.findByStatusOutboxOrderByDataCriacaoAsc(StatusOutbox.PENDENTE);
    }

    // publica aquele evento no broker, espera o a resposta do Publish confirms e retorna boolean
    private boolean publicarEvento(OutboxEvent event) throws InterruptedException {

        Message message = montarMensagem(event);
        CorrelationData correlationData = new CorrelationData(UUID.randomUUID().toString());

        try {
            rabbitTemplate.send("pagamentos.ex", event.getRoutingKey(), message, correlationData);

            // bloqueia a thread (síncrona) por até 5 segundos esperando o ACK ou NACK que o publish confirms devolve. Caso nao mande nos 5s da timeout
            CorrelationData.Confirm confirm = correlationData.getFuture().get(5, TimeUnit.SECONDS);

            // se a mensagem chegou no broker, confirma o processamento
            if (confirm.ack()) {
                event.setStatusOutbox(StatusOutbox.ENVIADO);
                event.setDataEnvio(LocalDateTime.now());
                outboxRepository.save(event);
                log.info("Mensagem publicada com sucesso. EventId: {}. Data Envio: {}.", event.getId(), event.getDataEnvio());
                return true;
            } else {
                errorPublicacao(event, null);
                return false;
            }
        } catch (AmqpException | ExecutionException | TimeoutException e) {
            errorPublicacao(event, e);
            return false;
        }
    }

    private void errorPublicacao(OutboxEvent event, Exception exception) {
        event.setTentativas(event.getTentativas() + 1);
        if (Duration.between(event.getDataCriacao(), LocalDateTime.now()).compareTo(TEMPO_MAXIMO) > 0) {
            event.setStatusOutbox(StatusOutbox.FALHA);
            log.error("[ERROR] Evento abandonado após exceder o tempo máximo " +
                    "PedidoId: {}. " +
                    "EventId: {}. " +
                    "Routing key: {}. " +
                    "Tentativas: {}. " +
                    "Status Outbox: {}", event.getPedidoId(), event.getId(), event.getRoutingKey(), event.getTentativas(), event.getStatusOutbox());
        }
        outboxRepository.save(event);

         if (exception != null && event.getStatusOutbox() != StatusOutbox.FALHA) {
            log.error("[ERROR] Falha na publicação do evento. " +
                    "EventId: {}. " +
                    "Routing key: {}. " +
                    "Tentativas: {}. " +
                    "Tipo de execeção: [{}]. " +
                    "Causa: ", event.getId(), event.getRoutingKey(), event.getTentativas(), exception.getClass(), exception);
        } else if (event.getStatusOutbox() != StatusOutbox.FALHA){
            log.error("[ERROR] Falha na publicação do evento. " +
                    "EventId: {}. " +
                    "Routing key: {}. " +
                    "Tentativas: {}. ", event.getId(), event.getRoutingKey(), event.getTentativas());
        }
    }
}