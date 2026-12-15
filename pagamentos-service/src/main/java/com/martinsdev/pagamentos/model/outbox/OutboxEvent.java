package com.martinsdev.pagamentos.model.outbox;

import com.martinsdev.pagamentos.model.enums.StatusOutbox;
import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

@Document(collection = "outbox")
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Getter
@Setter
@EqualsAndHashCode(of = "id")
public class OutboxEvent {

    @Id
    private String id;
    private Long pedidoId;
    private String routingKey;
    private String payload;
    private String traceparent;
    private StatusOutbox statusOutbox;
    @Builder.Default()
    private Integer tentativas = 0;
    private LocalDateTime dataEnvio;
    private LocalDateTime dataCriacao;
}
