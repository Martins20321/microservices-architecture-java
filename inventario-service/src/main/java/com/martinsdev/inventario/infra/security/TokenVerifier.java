package com.martinsdev.inventario.infra.security;

import com.auth0.jwt.JWT;

import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.martinsdev.inventario.infra.exception.InvalidTokenException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;


@Service
@RequiredArgsConstructor
public class TokenVerifier {

    private final PublicKeyProvider publicKeyProvider;

    public AuthenticatedUser verify(String token) {
        try {
            Algorithm algorithm = Algorithm.RSA256(publicKeyProvider.rsaPublicKey(), null);
            DecodedJWT verifier = JWT.require(algorithm)
                    .withIssuer("auth-service")
                    .build()
                    .verify(token);

            if ((verifier.getClaim("user_id").asString() == null || verifier.getClaim("user_id").asString().isBlank())
            || (verifier.getSubject() == null || verifier.getSubject().isBlank())) {
                throw new InvalidTokenException("Invalid or expired token JWT");
            }

            return new AuthenticatedUser(verifier.getClaim("user_id").asString(), verifier.getSubject());

        } catch (JWTVerificationException exception){
            throw new InvalidTokenException("Invalid or expired token JWT", exception);
        }
    }
}
