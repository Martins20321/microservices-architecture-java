package com.martinsdev.notificacoes.event;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record PagamentoConcluidoNotificacaoEvent(Long pedidoId,
                                                 LocalDateTime dataCriacaoPedido,
                                                 List<ItemNotificacao> itens,
                                                 BigDecimal valorTotal) {
}

