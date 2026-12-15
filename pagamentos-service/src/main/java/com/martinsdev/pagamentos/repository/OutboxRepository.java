package com.martinsdev.pagamentos.repository;

import com.martinsdev.pagamentos.model.outbox.OutboxEvent;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface OutboxRepository extends MongoRepository<OutboxEvent, String> {
}
