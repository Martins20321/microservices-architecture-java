package com.martinsdev.pagamentos.service;

import com.martinsdev.pagamentos.dto.PagamentoCriarRequestDTO;
import com.martinsdev.pagamentos.dto.PagamentoResponseDTO;
import com.martinsdev.pagamentos.event.*;
import com.martinsdev.pagamentos.infra.client.PedidoClient;
import com.martinsdev.pagamentos.infra.client.dto.ItemPedidoDTO;
import com.martinsdev.pagamentos.infra.client.dto.PedidoDTO;
import com.martinsdev.pagamentos.infra.client.dto.StatusPedido;
import com.martinsdev.pagamentos.infra.exception.InvalidOperationException;
import com.martinsdev.pagamentos.infra.exception.ResourceNotFoundException;
import com.martinsdev.pagamentos.infra.exception.ServiceUnavailableException;
import com.martinsdev.pagamentos.model.ItemSnapshot;
import com.martinsdev.pagamentos.model.Pagamento;
import com.martinsdev.pagamentos.model.enums.StatusPagamento;
import com.martinsdev.pagamentos.repository.PagamentoRepository;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapSetter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class PagamentoService {

    private final PagamentoRepository repository;
    private final PedidoClient pedidoClient;
    private final RabbitTemplate rabbitTemplate;
    private final OutboxService outboxService;

    public Page<PagamentoResponseDTO> buscarTodos(Pageable pageable) {
        return repository.findAll(pageable).map(PagamentoResponseDTO::new);
    }

    public PagamentoResponseDTO buscarPorId(String id) {
        return repository.findById(id).map(PagamentoResponseDTO::new)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @CircuitBreaker(name = "criarPagamento", fallbackMethod = "fallbackCriarPagamento")
    public PagamentoResponseDTO criarPagamento(PagamentoCriarRequestDTO pagamentoDTO) {
        //código para buscar um pedido pelo OpenFeing
        try {
            PedidoDTO pedido = pedidoClient.buscarPedido(pagamentoDTO.pedidoId());

            //Existe um pagamento relacionado a um pedidoId onde não seja com o Status CANCELADO
            if (repository.existsByPedidoIdAndStatusNot(pedido.id(), StatusPagamento.CANCELADO)) {
                throw new InvalidOperationException("There is already an active payment for this order");
            }

            if (pedido.status() == StatusPedido.CANCELADO) {
                throw new InvalidOperationException("Cannot create payment for a cancelled order");
            }

            List<ItemPedidoDTO> itens = pedido.itens(); // converte os itens recebidos em DTOs

            // obtendo o valor de cada item para montar o pagamento - extraindo o valor e agregando o valor em um unico
            BigDecimal valorTotal = itens.stream().map(item -> item.valorUnitario()
                    .multiply(BigDecimal.valueOf(item.quantidade()))).reduce(BigDecimal.ZERO, BigDecimal::add);

            Pagamento pagamento = Pagamento.builder()
                    .pedidoId(pagamentoDTO.pedidoId())
                    .valor(valorTotal)
                    .status(StatusPagamento.PENDENTE)
                    .formaPagamento(pagamentoDTO.formaPagamento())
                    .dataCriacaoPedido(pedido.dataCriacao())
                    .dataCriacao(LocalDateTime.now())
                    .dataAtualizacao(LocalDateTime.now())
                    .itens(itens.stream().map(ItemSnapshot::new).toList()) // converte DTO para Snapshot
                    .build();

            repository.save(pagamento);

            //Utilizando o Publisher Confirms
            CorrelationData correlationData = new CorrelationData(UUID.randomUUID().toString());
            rabbitTemplate.convertAndSend("pagamentos.ex",
                    "pagamento.aguardado-pedido",
                    new PagamentoCriadoEvent(pagamentoDTO.pedidoId()),
                    message -> {
                        // setter - ensinando o TextMapPropagator como escrever no MessageProperties
                        TextMapSetter<MessageProperties> setter = (carrier, key, value) -> carrier.setHeader(key, value);

                        GlobalOpenTelemetry.get()
                                .getPropagators()
                                .getTextMapPropagator()
                                .inject(Context.current(), message.getMessageProperties(), setter);

                        return message;
                    }
                    , correlationData);

            return new PagamentoResponseDTO(pagamento);
        } catch (FeignException.NotFound e) {
            throw new ResourceNotFoundException(pagamentoDTO.pedidoId().toString());
        }
    }

    @Transactional // irá garantir atomicidade em tres documentos diferentes (transacao multi-documentos)
    public PagamentoResponseDTO aprovarPagamento(String id) {
        Pagamento pagamento = buscarPagamentoPendente(id);

        pagamento.setStatus(StatusPagamento.APROVADO);
        pagamento.setDataAtualizacao(LocalDateTime.now());

        repository.save(pagamento);

        // gravar o evento no banco outbox
        // evento para pedidos e inventario
        outboxService.gravarEvent(pagamento.getPedidoId(), "pagamento.aprovado", new PagamentoConcluidoEvent(pagamento.getPedidoId()));
        // evento especifico para o notificacoes e montar o email usando o snapshot
        outboxService.gravarEvent(pagamento.getPedidoId(),
                "pagamento.aprovado-notificacao",
                new PagamentoConcluidoNotificacaoEvent(pagamento.getPedidoId(),
                        pagamento.getDataCriacaoPedido(),
                        pagamento.getItens().stream().map(itemSnapshot -> converterItemSnapshot(itemSnapshot)).toList(),
                        pagamento.getValor()));

        //Passando já com o JacksonConveter, com exchange e a routing key
//        CorrelationData correlationData = new CorrelationData(UUID.randomUUID().toString());
//        rabbitTemplate.convertAndSend("pagamentos.ex",
//                "pagamento.aprovado",
//                new PagamentoConcluidoEvent(pagamento.getPedidoId()),
//                message -> {
//                    TextMapSetter<MessageProperties> setter = (carrier, key, value) -> carrier.setHeader(key, value);
//
//                    GlobalOpenTelemetry.get()
//                            .getPropagators()
//                            .getTextMapPropagator()
//                            .inject(Context.current(), message.getMessageProperties(), setter);
//
//                    return message;
//                }
//                , correlationData);
//
//        // publicar uma nova mensagem especificamente ao servico de notificacoes para poder fazer a montagem do email
//        // em caso de uma das mensagens falhar, sera tratada futuramente com Transactional Outbox
//        CorrelationData correlationDataNotificacao = new CorrelationData(UUID.randomUUID().toString());
//        rabbitTemplate.convertAndSend("pagamentos.ex",
//                "pagamento.aprovado-notificacao", // routing key especifica
//                new PagamentoConcluidoNotificacaoEvent(pagamento.getPedidoId(),
//                        pagamento.getDataCriacaoPedido(),
//                        pagamento.getItens().stream().map(itemSnapshot -> converterItemSnapshot(itemSnapshot)).toList(),
//                        pagamento.getValor()),
//                message -> {
//                    TextMapSetter<MessageProperties> setter = ((carrier, key, value) -> carrier.setHeader(key, value));
//
//                    GlobalOpenTelemetry.get()
//                            .getPropagators()
//                            .getTextMapPropagator()
//                            .inject(Context.current(), message.getMessageProperties(), setter);
//
//                    return message;
//                },
//                correlationDataNotificacao);

        return new PagamentoResponseDTO(pagamento);
    }

    public PagamentoResponseDTO recusarPagamento(String id) {
        Pagamento pagamento = buscarPagamentoPendente(id);

        pagamento.setStatus(StatusPagamento.RECUSADO);
        pagamento.setDataAtualizacao(LocalDateTime.now());

        repository.save(pagamento);

        CorrelationData correlationData = new CorrelationData(UUID.randomUUID().toString());
        rabbitTemplate.convertAndSend("pagamentos.ex",
                "pagamento.recusado",
                new PagamentoRecusadoEvent(pagamento.getPedidoId()),
                message -> {
                    TextMapSetter<MessageProperties> setter = ((carrier, key, value) -> carrier.setHeader(key, value));

                    GlobalOpenTelemetry.get()
                            .getPropagators()
                            .getTextMapPropagator()
                            .inject(Context.current(), message.getMessageProperties(), setter);

                    return message;
                }
                , correlationData);

        CorrelationData correlationDataNotificacao = new CorrelationData(UUID.randomUUID().toString());
        rabbitTemplate.convertAndSend("pagamentos.ex",
                "pagamento.recusado-notificacao",
                new PagamentoRecusadoNotificacaoEvent(pagamento.getPedidoId(),
                        pagamento.getDataCriacaoPedido(),
                        pagamento.getItens().stream().map(itemSnapshot -> converterItemSnapshot(itemSnapshot)).toList(),
                        pagamento.getValor()),
                message -> {
            TextMapSetter<MessageProperties> setter = (carrier, key, value) -> carrier.setHeader(key, value);

            GlobalOpenTelemetry.get()
                    .getPropagators()
                    .getTextMapPropagator()
                    .inject(Context.current(), message.getMessageProperties(), setter);

            return message;
                }
                , correlationDataNotificacao);

        return new PagamentoResponseDTO(pagamento);
    }

    public void cancelarPagamento(String id) {
        Pagamento pagamento = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(id));

        pagamento.setStatus(StatusPagamento.CANCELADO);
        pagamento.setDataAtualizacao(LocalDateTime.now());
        repository.save(pagamento);
    }

    private Pagamento buscarPagamentoPendente(String id) {
        Pagamento pagamento = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(id));

        if (pagamento.getStatus() != StatusPagamento.PENDENTE) {
            throw new InvalidOperationException("This operation is not valid! Changes can only be made when the status is PENDING.");
        }

        return pagamento;
    }

    //Métodos de fallback
    public PagamentoResponseDTO fallbackCriarPagamento(PagamentoCriarRequestDTO pagamentoDTO, Exception e) {
        log.error("Fallback de criar pagamento, motivado pelo: ", e);
        throw new ServiceUnavailableException("Serviço indisponível no momento. Tente novamente mais tarde.");
    }

    private static ItemNotificacao converterItemSnapshot(ItemSnapshot itemSnapshot) {
        return new ItemNotificacao(itemSnapshot.produtoId(),
                itemSnapshot.nome(),
                itemSnapshot.quantidade(),
                itemSnapshot.valorUnitario());
    }
}
