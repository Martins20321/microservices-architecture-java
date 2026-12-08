package com.martinsdev.pagamentos.model;

import com.martinsdev.pagamentos.infra.client.dto.ItemPedidoDTO;

import java.math.BigDecimal;

public record ItemSnapshot(Long produtoId,
                           String nome,
                           Integer quantidade,
                           BigDecimal valorUnitario) {

    public ItemSnapshot(ItemPedidoDTO itemDTO) {
        this(itemDTO.produtoId(), itemDTO.nome(), itemDTO.quantidade(), itemDTO.valorUnitario());
    }
}
