package com.martinsdev.pagamentos.infra.exception;

import com.auth0.jwt.exceptions.JWTVerificationException;

public class InvalidTokenException extends RuntimeException {
    public InvalidTokenException(String message) {
        super(message);
    }

    public InvalidTokenException(String message, JWTVerificationException exception) {
        super(message, exception);
    }
}
