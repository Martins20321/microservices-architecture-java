package com.martinsdev.pagamentos.repository;

import com.martinsdev.pagamentos.model.enums.StatusOutbox;
import com.martinsdev.pagamentos.model.outbox.OutboxEvent;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface OutboxRepository extends MongoRepository<OutboxEvent, String> {

    List<OutboxEvent> findByStatusOutboxOrderByDataCriacaoAsc(StatusOutbox statusOutbox);
}
