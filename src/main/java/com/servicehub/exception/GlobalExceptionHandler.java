package com.servicehub.exception;

import com.servicehub.exception.RestErrors.FieldError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import tools.jackson.databind.exc.InvalidFormatException;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final String INVALID_DATA = "A requisição contém dados inválidos.";

    @ExceptionHandler(ConcurrencyFailureException.class)
    public ResponseEntity<?> handleConcurrentChange(HttpServletRequest request) {
        return buildError(request, HttpStatus.CONFLICT, "business-rule", "O registro está sendo alterado. Tente novamente.");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<?> handleValidation(MethodArgumentNotValidException exception, HttpServletRequest request) {
        var errors = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldError(error.getField(), error.getDefaultMessage())).toList();
        return validationError(request, errors);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<?> handleMethodValidation(HandlerMethodValidationException exception, HttpServletRequest request) {
        if (exception.isForReturnValue()) return unexpectedError(request, exception);
        var errors = exception.getParameterValidationResults().stream().flatMap(result -> {
            if (result instanceof ParameterErrors nested && nested.hasFieldErrors()) {
                return nested.getFieldErrors().stream()
                        .map(error -> new FieldError(error.getField(), error.getDefaultMessage()));
            }
            String field = result.getMethodParameter().getParameterName();
            return result.getResolvableErrors().stream().map(error -> new FieldError(field, error.getDefaultMessage()));
        }).toList();
        return validationError(request, errors);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<?> handleConstraintValidation(ConstraintViolationException exception, HttpServletRequest request) {
        var errors = exception.getConstraintViolations().stream().map(violation -> {
            String path = violation.getPropertyPath().toString();
            return new FieldError(path.substring(path.lastIndexOf('.') + 1), violation.getMessage());
        }).toList();
        return validationError(request, errors);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<?> handleForbidden(HttpServletRequest request) {
        return buildError(request, HttpStatus.FORBIDDEN, "forbidden", "Acesso negado.");
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<?> handleUnauthenticated(HttpServletRequest request) {
        return buildError(request, HttpStatus.UNAUTHORIZED, "unauthorized", "Autenticação necessária ou credenciais inválidas.");
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<?> handleNotFound(ResourceNotFoundException exception, HttpServletRequest request) {
        return buildError(request, HttpStatus.NOT_FOUND, "not-found", exception.getMessage());
    }

    @ExceptionHandler(EmailAlreadyExistsException.class)
    public ResponseEntity<?> handleDuplicateEmail(EmailAlreadyExistsException exception, HttpServletRequest request) {
        return buildError(request, HttpStatus.CONFLICT, "email-already-exists", exception.getMessage());
    }

    @ExceptionHandler(InvalidTransitionException.class)
    public ResponseEntity<?> handleInvalidTransition(InvalidTransitionException exception, HttpServletRequest request) {
        return buildError(request, HttpStatus.CONFLICT, "invalid-transition", exception.getMessage());
    }

    @ExceptionHandler(BusinessConflictException.class)
    public ResponseEntity<?> handleConflict(BusinessConflictException exception, HttpServletRequest request) {
        return buildError(request, HttpStatus.CONFLICT, "business-rule", exception.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<?> handleBadRequest(IllegalArgumentException exception, HttpServletRequest request) {
        return buildError(request, HttpStatus.BAD_REQUEST, "validation-error", exception.getMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<?> handleMalformedRequest(HttpMessageNotReadableException exception, HttpServletRequest request) {
        if (RestErrors.usesProblemDetail(request) && exception.getCause() instanceof InvalidFormatException invalid
                && !invalid.getPath().isEmpty()) {
            String field = invalid.getPath().getLast().getPropertyName();
            String message = formatMessage(invalid.getTargetType());
            return validationError(request, List.of(new FieldError(field, message)));
        }
        return buildError(request, HttpStatus.BAD_REQUEST, "validation-error", INVALID_DATA);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<?> handleParameterType(MethodArgumentTypeMismatchException exception, HttpServletRequest request) {
        if (RestErrors.usesProblemDetail(request)) {
            return validationError(request,
                    List.of(new FieldError(exception.getName(), formatMessage(exception.getRequiredType()))));
        }
        return buildError(request, HttpStatus.BAD_REQUEST, "validation-error", INVALID_DATA);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<?> handleIntegrityConflict(HttpServletRequest request) {
        return buildError(request, HttpStatus.CONFLICT, "business-rule",
                "A operação conflita com um registro existente ou com dados vinculados.");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> handleFrameworkError(Exception exception, HttpServletRequest request) {
        if (exception instanceof ErrorResponse error && error.getStatusCode().is4xxClientError()) {
            HttpStatus status = HttpStatus.valueOf(error.getStatusCode().value());
            String type = switch (status) {
                case BAD_REQUEST -> "validation-error";
                case NOT_FOUND -> "not-found";
                case METHOD_NOT_ALLOWED -> "method-not-allowed";
                case NOT_ACCEPTABLE -> "not-acceptable";
                case UNSUPPORTED_MEDIA_TYPE -> "unsupported-media-type";
                default -> "bad-request";
            };
            String detail = switch (status) {
                case NOT_FOUND -> "Recurso não encontrado.";
                case UNSUPPORTED_MEDIA_TYPE -> "O tipo de conteúdo enviado não é suportado.";
                default -> INVALID_DATA;
            };
            var result = buildError(request, status, type, detail);
            return ResponseEntity.status(status).headers(error.getHeaders()).headers(result.getHeaders()).body(result.getBody());
        }
        return unexpectedError(request, exception);
    }

    private ResponseEntity<?> unexpectedError(HttpServletRequest request, Exception exception) {
        log.error("Erro ao processar {} {}", request.getMethod(), request.getRequestURI(), exception);
        return buildError(request, HttpStatus.INTERNAL_SERVER_ERROR, "internal-error",
                "Erro inesperado. Informe o X-Request-Id da resposta ao solicitar suporte.");
    }

    private String formatMessage(Class<?> expectedType) {
        if (expectedType == Boolean.class || expectedType == boolean.class) return "Informe true ou false.";
        if (expectedType != null && expectedType.isEnum()) {
            return "Valores aceitos: " + String.join(", ", Arrays.stream(expectedType.getEnumConstants())
                    .map(value -> ((Enum<?>) value).name()).toList()) + ".";
        }
        return "Formato inválido.";
    }

    private ResponseEntity<?> validationError(HttpServletRequest request, List<FieldError> errors) {
        var ordered = errors.stream().filter(error -> error.message() != null)
                .sorted(Comparator.comparing(FieldError::message)).toList();
        if (!RestErrors.usesProblemDetail(request)) {
            return buildError(request, HttpStatus.BAD_REQUEST, "validation-error",
                    ordered.isEmpty() ? INVALID_DATA : ordered.getFirst().message());
        }
        String detail = ordered.isEmpty() ? INVALID_DATA : ordered.size() == 1
                ? ordered.getFirst().message() : "Um ou mais campos estão inválidos.";
        return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(RestErrors.problem(HttpStatus.BAD_REQUEST, "validation-error", "Dados inválidos",
                        detail, request.getRequestURI(), ordered));
    }

    private ResponseEntity<?> buildError(HttpServletRequest request, HttpStatus status, String type, String detail) {
        var response = ResponseEntity.status(status);
        if (status == HttpStatus.UNAUTHORIZED) response.header("WWW-Authenticate", "Bearer realm=\"ServiceHub\"");
        if (RestErrors.usesProblemDetail(request)) {
            String title = switch (type) {
                case "invalid-transition" -> "Transição de status inválida";
                case "validation-error" -> "Dados inválidos";
                default -> status.getReasonPhrase();
            };
            return response.contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(RestErrors.problem(status, type, title, detail, request.getRequestURI(), List.of()));
        }
        return response.body(RestErrors.legacy(status, detail, request.getRequestURI()));
    }
}
