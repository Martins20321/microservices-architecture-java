package com.martinsdev.pagamentos.service;

import com.martinsdev.pagamentos.event.PagamentoCriadoEvent;
import com.martinsdev.pagamentos.model.Pagamento;
import com.martinsdev.pagamentos.repository.PagamentoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PagamentoPersistenciaService {

    private final PagamentoRepository repository;
    private final OutboxService outboxService;

    // classe e metodo criados para garantir que o @Transactional funcione e seja um operacao atômica com PROXY
    @Transactional
    public void salvarComEvento(Pagamento pagamento) {

        repository.save(pagamento);
        outboxService.gravarEvent(pagamento.getPedidoId(), "pagamento.aguardado-pedido", new PagamentoCriadoEvent(pagamento.getPedidoId()));

    }
}
