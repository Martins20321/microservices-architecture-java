package com.martinsdev.pedidos.infra.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.martinsdev.pedidos.infra.exception.InvalidTokenException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class TokenVerifier {

    private final PublicKeyProvider publicKeyProvider;

    public AuthenticatedUser verify(String token) {
        try {
            Algorithm algorithm = Algorithm.RSA256(publicKeyProvider.rsaPublicKey(), null);
            DecodedJWT verify = JWT.require(algorithm)
                    .withIssuer("auth-service")
                    .build()
                    .verify(token);

            if ((verify.getClaim("user_id").asString() == null || verify.getClaim("user_id").asString().isBlank())
                    || (verify.getSubject() == null || verify.getSubject().isBlank())) {
                throw new InvalidTokenException("Invalid or expired token JWT");
            }

            return new AuthenticatedUser(verify.getClaim("user_id").asString(), verify.getSubject());

        } catch (JWTVerificationException exception){
            throw new InvalidTokenException("Invalid or expired token JWT", exception);
        }
    }
}
