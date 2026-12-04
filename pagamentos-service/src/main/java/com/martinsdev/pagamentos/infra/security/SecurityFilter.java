package com.martinsdev.pagamentos.infra.security;

import com.martinsdev.pagamentos.infra.exception.ErrorResponse;
import com.martinsdev.pagamentos.infra.exception.InvalidTokenException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

@Component
@RequiredArgsConstructor
public class SecurityFilter extends OncePerRequestFilter {

    private final TokenVerifier tokenVerifier;
    private final ObjectMapper objectMapper;
    private static final List<String> rotasLiberadas = List.of("/actuator/health", "/actuator/info", "/actuator/prometheus",
            "/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**");
    private static final AntPathMatcher matcher = new AntPathMatcher();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {

        String token = recuperarToken(request);

        if (!shouldNotFilter(request)) {
            try{

                if (token == null) {
                    throw new InvalidTokenException("The JWT token wasn't sent in the request");
                }
                AuthenticatedUser verify = tokenVerifier.verify(token);

                UsernamePasswordAuthenticationToken authenticationToken = new UsernamePasswordAuthenticationToken(verify, null, List.of());
                SecurityContextHolder.getContext().setAuthentication(authenticationToken);
            } catch (InvalidTokenException exception) {
                HttpStatus status = HttpStatus.UNAUTHORIZED;
                ErrorResponse errorResponse = new ErrorResponse(Instant.now(), status.value(), "Invalid Token", exception.getMessage(), request.getRequestURI());
                String errorJson = objectMapper.writeValueAsString(errorResponse);
                response.setStatus(status.value());
                response.setContentType("application/json");
                response.getWriter().write(errorJson);
                return;
            }
        }

        filterChain.doFilter(request, response);
    }

    private String recuperarToken(HttpServletRequest request) {
        String authorizationHeader = request.getHeader("Authorization");

        if (authorizationHeader != null && authorizationHeader.startsWith("Bearer ")) {
            return authorizationHeader.replace("Bearer ", "").trim();
        }

        return null;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) throws ServletException {
        String path = request.getRequestURI();

        return rotasLiberadas.stream().anyMatch(rota -> matcher.match(rota, path)) && request.getMethod().equals(HttpMethod.GET.toString());
    }
}
