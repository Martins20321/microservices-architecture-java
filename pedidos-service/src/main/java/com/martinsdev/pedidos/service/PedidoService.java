package com.martinsdev.pedidos.service;

import com.martinsdev.pedidos.dto.ItemPedidoCriarRequestDTO;
import com.martinsdev.pedidos.dto.ItemPedidoDTO;
import com.martinsdev.pedidos.dto.PedidoCriarRequestDTO;
import com.martinsdev.pedidos.dto.PedidoResponseDTO;
import com.martinsdev.pedidos.infra.client.ProdutoClient;
import com.martinsdev.pedidos.infra.client.ProdutoDetailsReservaDTO;
import com.martinsdev.pedidos.infra.client.ReservarProdutoRequestDTO;
import com.martinsdev.pedidos.infra.exception.ResourceNotFoundException;
import com.martinsdev.pedidos.model.ItemPedido;
import com.martinsdev.pedidos.model.Pedido;
import com.martinsdev.pedidos.model.enums.StatusPedido;
import com.martinsdev.pedidos.repository.PedidoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class PedidoService {

    private final PedidoRepository repository;
    private final ProdutoClient produtoClient;

    public Page<PedidoResponseDTO> buscarTodos(Pageable pageable) {
        return repository.findAllWithItens(pageable).map(PedidoResponseDTO::new);
    }

    public PedidoResponseDTO buscarPorId(Long id) {
        return repository.findByIdWithItens(id).map(PedidoResponseDTO::new)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @Transactional // importante pois ou executa tudo ou nao executa nada, evitando que um pedido fique com itens vazios
    public PedidoResponseDTO criarPedido(PedidoCriarRequestDTO pedidoDTO) {
        List<ItemPedido> itens = new ArrayList<>();
        Pedido pedido = Pedido.builder().build();
        List<ItemPedidoDTO> itensDTO = new ArrayList<>(); // utilizado somente para melhor formatacao de resposta, incluindo o nome do produto

        pedido.setStatus(StatusPedido.REALIZADO);
        repository.save(pedido);

        for (ItemPedidoCriarRequestDTO item : pedidoDTO.itens()) {
            // solicita a reserva passando as informações necessarias
            ProdutoDetailsReservaDTO produtoReserva = produtoClient.solicitarReservaProduto(item.produtoId(), new ReservarProdutoRequestDTO(item.quantidade(), pedido.getId()));

            // salvando o item pedido no banco
            ItemPedido itemPedido = ItemPedido.builder()
                    .produtoId(produtoReserva.produtoId())
                    .nomeProduto(produtoReserva.nomeProduto())
                    .quantidade(item.quantidade())
                    .valorUnitario(produtoReserva.valorUnitario())
                    .build();

            ItemPedidoDTO itemPedidoDTO = new ItemPedidoDTO(itemPedido); // monta o DTO somente com os dados que agora o ItemPedido armazena e retira a montagem com produtoReserva

            itens.add(itemPedido);
            itensDTO.add(itemPedidoDTO);
        }

        // setando os itens do pedido apos a reserva
        pedido.setItens(itens);

        //setando para itemPedido
        itens.forEach(itemPedido -> itemPedido.setPedido(pedido));
        repository.save(pedido);

        return new PedidoResponseDTO(pedido);
    }

    //Quando pagamento for criado relacionado a esse pedido, informa o status AGUARDANDO_CONFIRMAR_PAGAMENTO
    @Transactional
    public PedidoResponseDTO aguardarPagamento(Long id) {
        Pedido pedido = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(id));

        pedido.setStatus(StatusPedido.AGUARDANDO_CONFIRMAR_PAGAMENTO);
        repository.save(pedido);

        return new PedidoResponseDTO(pedido);
    }

    @Transactional
    public PedidoResponseDTO confirmarPagamento(Long id) {
        Pedido pedido = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(id));

        pedido.setStatus(StatusPedido.CONFIRMADO);

        repository.save(pedido);
        return new PedidoResponseDTO(pedido);
    }

    //O pedido será cancelado ao recusar o pagamento
    @Transactional
    public PedidoResponseDTO recusarPagamento(Long id) {
        Pedido pedido = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(id));

        pedido.setStatus(StatusPedido.CANCELADO);

        repository.save(pedido);
        return new PedidoResponseDTO(pedido);
    }

    public void cancelarPedido(Long id) {
        Pedido pedido = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(id));
        pedido.setStatus(StatusPedido.CANCELADO);
        repository.save(pedido);
    }
}
