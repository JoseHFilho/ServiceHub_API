package com.servicehub.controller;

import com.servicehub.model.ServiceRequestStatus;
import com.servicehub.model.dto.RequestCreateDTO;
import com.servicehub.model.dto.RequestResponse;
import com.servicehub.model.dto.RequestStatusDTO;
import com.servicehub.model.dto.RestPageResponse;
import com.servicehub.model.dto.ReviewResponse;
import com.servicehub.model.dto.ReviewWriteDTO;
import com.servicehub.service.ReviewService;
import com.servicehub.service.ServiceRequestService;
import com.servicehub.validation.Pagination;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/service-requests")
@Tag(name = "Ordens de serviço v1")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("isAuthenticated()")
public class ServiceOrdersController {
    private final ServiceRequestService orders;
    private final ReviewService reviews;

    public ServiceOrdersController(ServiceRequestService orders, ReviewService reviews) {
        this.orders = orders;
        this.reviews = reviews;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('CLIENT', 'PROVIDER')")
    @Operation(summary = "Contratar serviço", description = "CLIENT ou PROVIDER pode contratar serviço alheio. A ordem inicia em PENDING com o preço atual do catálogo.")
    @ApiResponse(responseCode = "201", description = "Ordem criada.",
            headers = @Header(name = "Location", description = "URI da ordem criada.", schema = @Schema(example = "/api/v1/service-requests/31")))
    @ApiResponse(responseCode = "400", description = "Dados da contratação inválidos.")
    @ApiResponse(responseCode = "401", description = "Autenticação necessária ou inválida.")
    @ApiResponse(responseCode = "403", description = "Contratação exclusiva de CLIENT ou PROVIDER.")
    @ApiResponse(responseCode = "404", description = "Serviço inexistente.")
    @ApiResponse(responseCode = "409", description = "Serviço próprio ou inativo.")
    public ResponseEntity<RequestResponse> create(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = RequestCreateDTO.class),
                    examples = @ExampleObject(value = "{\"serviceId\":12,\"notes\":\"Portaria recebe o prestador\"}")))
            @Valid @RequestBody RequestCreateDTO body) {
        var result = orders.createForCurrentCustomer(body);
        return ResponseEntity.created(URI.create("/api/v1/service-requests/" + result.id())).body(result);
    }

    @GetMapping
    @Operation(summary = "Listar ordens de serviço", description = "Participantes veem suas ordens. Use role=client ou role=provider para filtrar a participação. ADMIN vê todas.")
    @ApiResponse(responseCode = "200", description = "Página de ordens autorizadas.")
    @ApiResponse(responseCode = "400", description = "Filtro ou paginação inválidos.")
    @ApiResponse(responseCode = "401", description = "Autenticação necessária ou inválida.")
    public RestPageResponse<RequestResponse> list(
            @RequestParam(required = false) ServiceRequestStatus status,
            @RequestParam(required = false) @Pattern(regexp = "client|provider", message = "Informe client ou provider.") String role,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt,desc") String sort) {
        var pageable = Pagination.rest(page, size, sort, "createdAt", "updatedAt", "scheduledAt", "status", "totalPrice", "id");
        return RestPageResponse.from(orders.listForCurrentUser(status, role, pageable));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consultar ordem", description = "Acesso limitado ao contratante, ao prestador do serviço e a ADMIN.")
    @ApiResponse(responseCode = "200", description = "Ordem autorizada.")
    @ApiResponse(responseCode = "401", description = "Autenticação necessária ou inválida.")
    @ApiResponse(responseCode = "403", description = "Usuário sem acesso à ordem.")
    @ApiResponse(responseCode = "404", description = "Ordem inexistente.")
    public RequestResponse get(@PathVariable @Positive Long id) {
        return orders.get(id);
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "Alterar status da ordem", description = "Prestador ou ADMIN pode aceitar, iniciar e concluir em sequência. Em PENDING ou ACCEPTED, contratante, prestador e ADMIN podem cancelar.")
    @ApiResponse(responseCode = "200", description = "Status atualizado.")
    @ApiResponse(responseCode = "400", description = "Status ou identificador inválidos.")
    @ApiResponse(responseCode = "401", description = "Autenticação necessária ou inválida.")
    @ApiResponse(responseCode = "403", description = "Usuário sem permissão para a transição.")
    @ApiResponse(responseCode = "404", description = "Ordem inexistente.")
    @ApiResponse(responseCode = "409", description = "Transição inválida para o status atual.")
    public RequestResponse changeStatus(@PathVariable @Positive Long id, @Valid @RequestBody RequestStatusDTO body) {
        return orders.changeStatus(id, body);
    }

    @PostMapping("/{id}/reviews")
    @PreAuthorize("hasAnyRole('CLIENT', 'PROVIDER')")
    @Operation(summary = "Avaliar ordem concluída", description = "O contratante pode publicar uma avaliação depois de COMPLETED.")
    @ApiResponse(responseCode = "201", description = "Avaliação criada.",
            headers = @Header(name = "Location", description = "URI pública da avaliação.", schema = @Schema(example = "/api/v1/reviews/4")))
    @ApiResponse(responseCode = "400", description = "Nota, comentário ou identificador inválido.")
    @ApiResponse(responseCode = "401", description = "Autenticação necessária ou inválida.")
    @ApiResponse(responseCode = "403", description = "Publicação exclusiva de quem contratou a ordem.")
    @ApiResponse(responseCode = "404", description = "Ordem inexistente.")
    @ApiResponse(responseCode = "409", description = "Ordem não concluída ou já avaliada.")
    public ResponseEntity<ReviewResponse> createReview(@PathVariable @Positive Long id,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ReviewWriteDTO.class),
                    examples = @ExampleObject(value = "{\"rating\":5,\"comment\":\"Serviço excelente\"}")))
            @Valid @RequestBody ReviewWriteDTO body) {
        var result = reviews.createForCurrentCustomer(id, body);
        return ResponseEntity.created(URI.create("/api/v1/reviews/" + result.id())).body(result);
    }
}
