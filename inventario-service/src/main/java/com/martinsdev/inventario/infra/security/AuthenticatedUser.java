package com.martinsdev.inventario.infra.security;

public record AuthenticatedUser(String user_id,
                                String email) {
}
