package com.martinsdev.pagamentos.model;

import java.math.BigDecimal;

public record ItemSnapshot(Long produtoId,
                           String nome,
                           Integer quantidade,
                           BigDecimal valorUnitario) {
}
