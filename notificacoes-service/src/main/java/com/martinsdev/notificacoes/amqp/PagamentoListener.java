package com.martinsdev.notificacoes.amqp;

import com.martinsdev.notificacoes.event.PagamentoConcluidoNotificacaoEvent;
import com.martinsdev.notificacoes.event.PagamentoRecusadoNotificacaoEvent;
import com.rabbitmq.client.Channel;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.stream.Collectors;


@Service
@RequiredArgsConstructor
public class PagamentoListener {

    private static final Logger log = LoggerFactory.getLogger(PagamentoListener.class);
    private final JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String destinatario; //Fixo por enquanto, iremos adicionar autenticacao

    @RabbitListener(queues = "pagamento.aprovado-notificacao", containerFactory = "simpleRabbitListenerContainerFactory")
    public void receivePagamentoAprovado(@Payload PagamentoConcluidoNotificacaoEvent pagamentoConcluidoEvent,
                                         Channel channel,
                                         @Header(AmqpHeaders.DELIVERY_TAG) Long deliveryTag) throws IOException {

        NumberFormat moedaFormat = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("pt-BR"));
        //iterando e já formatando os pedidos
        String itensFormatados = pagamentoConcluidoEvent.itens().stream().map(
                item -> "- Produto: " + item.nome() + "\n"
                                + "    Quantidade: " + item.quantidade() + "\n"
                                + "    Valor: " + moedaFormat.format(item.valorUnitario()))
                .collect(Collectors.joining("\n\n"));

        String dataFormatada = pagamentoConcluidoEvent.dataCriacaoPedido().format(DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm:ss"));

        SimpleMailMessage mailMessage = new SimpleMailMessage();
        mailMessage.setTo(destinatario);
        mailMessage.setSubject("Pagamento confirmado - Pedido #" + pagamentoConcluidoEvent.pedidoId());
        mailMessage.setText(String.format("""
                        Prezado(a) cliente,
                
                        Informamos que o pagamento referente ao seu pedido #%d, realizado %s, foi aprovado com sucesso.
                
                        Itens do pedido:
                        %s
                        
                        Valor total do pedido: %s
                        
                        Seu pedido está confirmado e seguirá para as próximas etapas de processamento.
                
                        Agradecemos a confiança em nossos serviços.
                
                        Atenciosamente,
                        Equipe de Atendimento
                        """, pagamentoConcluidoEvent.pedidoId(), dataFormatada, itensFormatados, moedaFormat.format(pagamentoConcluidoEvent.valorTotal())));

        mailSender.send(mailMessage);
        channel.basicAck(deliveryTag, false); //Só confirma a mensagem depois do envio da mensagem

        log.info("[CONFIRM] Email enviado com sucesso referente ao pedido: {}", pagamentoConcluidoEvent.pedidoId());
    }

    // usando o snapshot de pedido e itens que foi tirado e enviado pelo servico de pagamentos
    @RabbitListener(queues = "pagamento.recusado-notificacao", containerFactory = "simpleRabbitListenerContainerFactory")
    public void receivePagamentoRecusado(@Payload PagamentoRecusadoNotificacaoEvent pagamentoRecusado,
                                         Channel channel,
                                         @Header(AmqpHeaders.DELIVERY_TAG) Long deliveryTag) throws IOException {
        NumberFormat moedaFormat = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("pt-BR"));

        String itensFormatados = pagamentoRecusado.itens().stream().map(
                item -> "- Produto: " + item.nome() + "\n"
                        + "    Quantidade: " + item.quantidade() + "\n"
                        + "    Valor: " + moedaFormat.format(item.valorUnitario()))
                .collect(Collectors.joining("\n\n"));

        String dataFormatada = pagamentoRecusado.dataCriacaoPedido().format(DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm:ss"));

        SimpleMailMessage mailMessage = new SimpleMailMessage();
        mailMessage.setTo(destinatario);
        mailMessage.setSubject("Pagamento não aprovado - Pedido #" + pagamentoRecusado.pedidoId());
        mailMessage.setText(String.format("""
                Prezado(a) cliente,
                
                Informamos que não foi possível confirmar o pagamento referente ao seu pedido #%d, realizado em %s.
                
                Itens do pedido:
                %s
                
                Valor total cancelado: %s
                
                O pedido foi cancelado em decorrência da recusa do pagamento.
                Caso deseje refazer a compra, entre em contato com nossa equipe ou tente novamente através de nossos canais oficiais.
                
                Atenciosamente,
                Equipe de Atendimento
                """, pagamentoRecusado.pedidoId(), dataFormatada, itensFormatados, moedaFormat.format(pagamentoRecusado.valorTotal())));

        mailSender.send(mailMessage);
        channel.basicAck(deliveryTag, false); //Só confirma a mensagem depois do envio da mensagem

        log.info("[CONFIRM] Email de recusado enviado com sucesso referente ao pedido: {}", pagamentoRecusado.pedidoId());
    }
}
