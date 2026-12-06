package com.martinsdev.inventario.infra.exception;

public class InvalidTokenException extends RuntimeException {
    public InvalidTokenException(String message) {
        super(message);
    }

    public InvalidTokenException(String message, Exception exception) {
        super(message, exception);
    }
}
