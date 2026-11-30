package com.martinsdev.pedidos.infra.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.martinsdev.pedidos.infra.exception.InvalidTokenException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class TokenVerifier {

    private final PublicKeyProvider publicKeyProvider;

    public String verify(String token) {
        try {
            Algorithm algorithm = Algorithm.RSA256(publicKeyProvider.rsaPublicKey(), null);
            return JWT.require(algorithm)
                    .withIssuer("auth-service")
                    .build()
                    .verify(token)
                    .getSubject();

        } catch (JWTVerificationException exception){
            throw new InvalidTokenException("Invalid or expired token JWT", exception);
        }
    }
}
