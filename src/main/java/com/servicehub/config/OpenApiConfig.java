package com.servicehub.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.tags.Tag;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class OpenApiConfig implements WebMvcConfigurer {
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addRedirectViewController("/swagger-ui.html", "/docs");
        registry.addViewController("/v3/api-docs").setViewName("forward:/api-docs");
    }

    @Bean
    public OpenAPI serviceHubOpenAPI() {
        return new OpenAPI().addTagsItem(new Tag().name("Monitoramento").description("Disponibilidade da aplicação e do banco de dados."))
                .info(new Info()
                .title("ServiceHub API")
                .version("1.0.0")
                .description("Use POST /api/v1/auth/login para obter o JWT e o botão Authorize para autenticar. Papéis e ativação são conferidos no banco a cada requisição.")
                .contact(new Contact().name("Projeto ServiceHub")
                        .url("https://github.com/JoseHFilho/ServiceHub_API")))
                .components(new Components().addSecuritySchemes("bearerAuth", new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
                        .description("JWT assinado retornado por POST /api/v1/auth/login."))
                        .addSchemas("ProblemDetail", problemSchema()));
    }

    private Schema<?> problemSchema() {
        var fieldError = new ObjectSchema()
                .addProperty("field", new StringSchema().example("price"))
                .addProperty("message", new StringSchema().example("deve ser maior que 0"));
        return new ObjectSchema()
                .addProperty("type", new StringSchema().format("uri").example("urn:servicehub:problem:validation-error"))
                .addProperty("title", new StringSchema().example("Dados inválidos"))
                .addProperty("status", new IntegerSchema().example(400))
                .addProperty("detail", new StringSchema().example("Um ou mais campos estão inválidos."))
                .addProperty("instance", new StringSchema().example("/api/v1/services"))
                .addProperty("timestamp", new StringSchema().format("date-time").example("2026-11-05T17:30:12Z"))
                .addProperty("errors", new ArraySchema().items(fieldError))
                .required(List.of("type", "title", "status", "detail", "instance", "timestamp"));
    }

    @Bean
    public OpenApiCustomizer documentSecurity() {
        return api -> {
            if (api.getPaths() == null) return;
            api.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> {
                if (path.startsWith("/api/users") && !(path.equals("/api/users") && method.name().equals("POST"))) {
                    operation.addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
                }
            }));
        };
    }

    @Bean
    public OpenApiCustomizer documentV1Problems() {
        var publicGets = Set.of("/api/v1/info", "/api/v1/services", "/api/v1/services/{id}",
                "/api/v1/services/{id}/reviews", "/api/v1/reviews/{id}");
        var publicPosts = Set.of("/api/v1/auth/login", "/api/v1/auth/register");
        return api -> {
            if (api.getPaths() == null) return;
            api.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> {
                boolean monitoring = path.startsWith("/actuator/metrics") || path.equals("/actuator/prometheus");
                if (!path.startsWith("/api/v1/") && !monitoring) return;
                boolean open = switch (method) {
                    case GET -> publicGets.contains(path);
                    case POST -> publicPosts.contains(path);
                    default -> false;
                };
                if (!open) {
                    if (operation.getSecurity() == null) operation.addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
                    operation.getResponses().putIfAbsent("401", new ApiResponse().description("Autenticação necessária ou inválida"));
                }
                if (monitoring) operation.getResponses().putIfAbsent("403", new ApiResponse().description("Acesso reservado a ADMIN"));
                operation.getResponses().forEach((code, response) -> {
                    if (code.matches("[45][0-9]{2}")) response.setContent(problemContent(path, code));
                });
            }));
        };
    }

    private Content problemContent(String path, String code) {
        String type = switch (code) {
            case "400" -> "validation-error";
            case "401" -> "unauthorized";
            case "403" -> "forbidden";
            case "404" -> "not-found";
            case "409" -> path.endsWith("/status") ? "invalid-transition"
                    : path.endsWith("/register") ? "email-already-exists" : "business-rule";
            default -> "internal-error";
        };
        String detail = switch (type) {
            case "validation-error" -> "Um ou mais campos estão inválidos.";
            case "unauthorized" -> "Autenticação necessária ou credenciais inválidas.";
            case "forbidden" -> "Acesso negado.";
            case "not-found" -> "Recurso não encontrado.";
            case "invalid-transition" -> "Não é possível mudar de COMPLETED para PENDING.";
            case "email-already-exists" -> "E-mail já cadastrado.";
            case "business-rule" -> "A operação conflita com o estado atual do recurso.";
            default -> "Erro inesperado. Informe o X-Request-Id da resposta ao solicitar suporte.";
        };
        var status = org.springframework.http.HttpStatus.valueOf(Integer.parseInt(code));
        return new Content().addMediaType("application/problem+json", new MediaType()
                .schema(new Schema<>().$ref("#/components/schemas/ProblemDetail"))
                .example(Map.of("type", "urn:servicehub:problem:" + type, "title", status.getReasonPhrase(),
                        "status", status.value(), "detail", detail, "instance", path.replace("{id}", "31"),
                        "timestamp", "2026-11-10T12:15:40Z")));
    }

    @Bean
    public OpenApiCustomizer documentHealth() {
        return api -> {
            if (api.getPaths() == null) return;
            if (api.getTags() != null) api.getTags().removeIf(tag -> "Actuator".equals(tag.getName()));
            api.getPaths().forEach((path, item) -> {
                if (path.startsWith("/actuator/health")) {
                    item.readOperations().forEach(operation -> {
                        operation.tags(List.of("Monitoramento"))
                            .summary("Consultar saúde da aplicação")
                            .description("Verifica a disponibilidade da aplicação e do banco de dados. Retorna 200 quando saudável ou 503 quando indisponível.");
                        operation.getResponses().addApiResponse("503", new ApiResponse().description("Aplicação ou banco indisponível"));
                    });
                } else if (path.equals("/actuator")) {
                    item.readOperations().forEach(operation -> operation.tags(List.of("Monitoramento"))
                            .summary("Consultar links de monitoramento")
                            .description("Lista os links dos endpoints de monitoramento habilitados na aplicação."));
                } else if (path.startsWith("/actuator/metrics") || path.equals("/actuator/prometheus")) {
                    item.readOperations().forEach(operation -> operation.tags(List.of("Monitoramento"))
                            .summary("Consultar métricas operacionais")
                            .description("Disponível apenas a ADMIN. Inclui as transições de ordem confirmadas."));
                }
            });
        };
    }
}
