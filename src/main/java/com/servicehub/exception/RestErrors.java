package com.servicehub.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import tools.jackson.databind.ObjectMapper;

public final class RestErrors {
    private RestErrors() { }

    public static boolean usesProblemDetail(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.equals("/api/v1") || path.startsWith("/api/v1/") || path.startsWith("/actuator/");
    }

    public record FieldError(String field, String message) { }

    public static ProblemDetail problem(HttpStatus status, String type, String title, String detail,
            String path, List<FieldError> errors) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("urn:servicehub:problem:" + type));
        problem.setTitle(title);
        problem.setInstance(URI.create(path));
        problem.setProperty("timestamp", Instant.now().toString());
        if (!errors.isEmpty()) problem.setProperty("errors", errors);
        return problem;
    }

    public static ApiError legacy(HttpStatus status, String detail, String path) {
        return new ApiError(LocalDateTime.now(), status.value(), status.getReasonPhrase(), detail, path);
    }

    public static void write(ObjectMapper mapper, HttpServletRequest request, HttpServletResponse response,
            HttpStatus status, String type, String detail) throws IOException {
        response.setStatus(status.value());
        response.setCharacterEncoding("UTF-8");
        String path = request.getRequestURI();
        if (usesProblemDetail(request)) {
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            mapper.writeValue(response.getOutputStream(), problem(status, type, status.getReasonPhrase(), detail, path, List.of()));
        } else {
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            mapper.writeValue(response.getOutputStream(), legacy(status, detail, path));
        }
    }
}
