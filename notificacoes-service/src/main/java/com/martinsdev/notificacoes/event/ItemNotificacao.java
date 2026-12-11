package com.martinsdev.notificacoes.event;

import java.math.BigDecimal;

public record ItemNotificacao(Long produtoId,
                              String nome,
                              Integer quantidade,
                              BigDecimal valorUnitario) {
}
