package com.martinsdev.pagamentos.infra.client;

import feign.RequestInterceptor;
import feign.RequestTemplate;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Component
public class FeignAuthorizationInterceptor implements RequestInterceptor {

    // 1. achar a requisicao de entrada que está no RequestContextHolder (Spring MVC) = Guarda a requisicao atual por meio de um 'ThreadLocal'
    // 2. converter o requestAttributes para ServletRequestAttributes pois o primeiro é genérico
    // 3. extrair o header da requisicao

    @Override
    public void apply(RequestTemplate template) {
        ServletRequestAttributes servletRequestAttributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();

        if (servletRequestAttributes == null) {
            return;
        }

        HttpServletRequest request = servletRequestAttributes.getRequest();
        String token = request.getHeader("Authorization");

        if (token == null) {
            return;
        }

        template.header("Authorization", token);
    }
}
