package com.martinsdev.pagamentos.infra.exception;

public class OutboxSerializationException extends RuntimeException {
    public OutboxSerializationException(String message) {
        super(message);
    }
}
