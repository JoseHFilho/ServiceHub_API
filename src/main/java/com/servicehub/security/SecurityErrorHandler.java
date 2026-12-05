package com.servicehub.security;

import com.servicehub.exception.RestErrors;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class SecurityErrorHandler implements AuthenticationEntryPoint, AccessDeniedHandler {
    private final ObjectMapper mapper;
    public SecurityErrorHandler(ObjectMapper mapper) {
        this.mapper = mapper;
    }
    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException exception)
            throws IOException {
        response.setHeader("WWW-Authenticate", "Bearer realm=\"ServiceHub\"");
        write(request, response, HttpStatus.UNAUTHORIZED, "unauthorized", "Autenticação necessária ou credenciais inválidas.");
    }
    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException exception)
            throws IOException {
        write(request, response, HttpStatus.FORBIDDEN, "forbidden", "Acesso negado.");
    }
    private void write(HttpServletRequest request, HttpServletResponse response, HttpStatus status, String type, String message)
            throws IOException {
        if (request.getRequestURI().equals(request.getContextPath() + "/graphql")) {
            response.setStatus(status.value());
            response.setContentType("application/json");
            response.setCharacterEncoding("UTF-8");
            String code = status.name();
            mapper.writeValue(response.getOutputStream(), Map.of("errors", List.of(Map.of(
                    "message", message, "extensions", Map.of("classification", code, "code", code)))));
            return;
        }
        RestErrors.write(mapper, request, response, status, type, message);
    }
}
