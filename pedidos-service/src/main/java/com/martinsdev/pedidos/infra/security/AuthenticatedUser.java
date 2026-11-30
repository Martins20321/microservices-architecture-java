package com.martinsdev.pedidos.infra.security;

public record AuthenticatedUser(String userId,
                                String email) {
}
