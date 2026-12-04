package com.martinsdev.pagamentos.infra.security;

public record AuthenticatedUser(String userId,
                                String email) {
}
