package com.servicehub.controller;

import com.servicehub.model.ServiceCategory;
import com.servicehub.model.dto.RestPageResponse;
import com.servicehub.model.dto.ReviewResponse;
import com.servicehub.model.dto.ServiceResponse;
import com.servicehub.model.dto.ServiceUpdateDTO;
import com.servicehub.model.dto.ServiceWriteDTO;
import com.servicehub.service.ReviewService;
import com.servicehub.service.ServiceOfferingService;
import com.servicehub.validation.Pagination;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/services")
@Tag(name = "Catálogo v1")
public class ServiceCatalogController {
    private final ServiceOfferingService offerings;
    private final ReviewService reviews;

    public ServiceCatalogController(ServiceOfferingService offerings, ReviewService reviews) {
        this.offerings = offerings;
        this.reviews = reviews;
    }

    @GetMapping
    @Operation(summary = "Listar o catálogo público", description = "Lista serviços ativos. q busca trechos do título sem diferenciar maiúsculas. Ordenação por createdAt, updatedAt, price, title, category ou id.")
    @ApiResponse(responseCode = "200", description = "Página de serviços ativos.")
    @ApiResponse(responseCode = "400", description = "Filtro ou paginação inválidos.")
    public RestPageResponse<ServiceResponse> list(@RequestParam(required = false) ServiceCategory category,
            @RequestParam(required = false) @Positive Long providerId,
            @RequestParam(required = false) @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal minPrice,
            @RequestParam(required = false) @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal maxPrice,
            @RequestParam(required = false) @Size(max = 150) String q,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt,desc") String sort) {
        var pageable = Pagination.rest(page, size, sort, "createdAt", "updatedAt", "price", "title", "category", "id");
        return RestPageResponse.from(offerings.listCatalog(category, providerId, minPrice, maxPrice, q, pageable));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consultar serviço", description = "Serviços inativos continuam visíveis ao dono e a ADMIN.")
    @ApiResponse(responseCode = "200", description = "Serviço visível.")
    @ApiResponse(responseCode = "404", description = "Serviço inexistente ou invisível.")
    public ServiceResponse get(@PathVariable @Positive Long id) {
        return offerings.getVisible(id);
    }

    @PostMapping
    @PreAuthorize("hasRole('PROVIDER')")
    @Operation(summary = "Publicar serviço", description = "O prestador é o PROVIDER autenticado.")
    @ApiResponse(responseCode = "201", description = "Serviço publicado.",
            headers = @Header(name = "Location", description = "URI do serviço criado.", schema = @Schema(example = "/api/v1/services/12")))
    @ApiResponse(responseCode = "400", description = "Dados inválidos.")
    @ApiResponse(responseCode = "401", description = "Autenticação necessária ou inválida.")
    @ApiResponse(responseCode = "403", description = "Publicação exclusiva de PROVIDER.")
    public ResponseEntity<ServiceResponse> create(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ServiceWriteDTO.class),
                    examples = @ExampleObject(value = "{\"title\":\"Troca de torneira\",\"description\":\"Inclui vedação\",\"price\":150.00,\"category\":\"ENCANAMENTO\"}")))
            @Valid @RequestBody ServiceWriteDTO body) {
        var result = offerings.createForCurrentProvider(body);
        return ResponseEntity.created(URI.create("/api/v1/services/" + result.id())).body(result);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('PROVIDER', 'ADMIN')")
    @Operation(summary = "Atualizar serviço", description = "Disponível ao dono ou ADMIN. Ordens abertas impedem a desativação.")
    @ApiResponse(responseCode = "200", description = "Serviço atualizado.")
    @ApiResponse(responseCode = "400", description = "Dados inválidos.")
    @ApiResponse(responseCode = "401", description = "Autenticação necessária ou inválida.")
    @ApiResponse(responseCode = "403", description = "Usuário sem acesso ao serviço.")
    @ApiResponse(responseCode = "404", description = "Serviço inexistente.")
    @ApiResponse(responseCode = "409", description = "Não é possível aplicar o estado informado ao serviço.")
    public ServiceResponse update(@PathVariable @Positive Long id, @Valid @RequestBody ServiceUpdateDTO body) {
        return offerings.update(id, body);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('PROVIDER', 'ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Desativar serviço", description = "Disponível ao dono ou ADMIN. Preserva o histórico do serviço.")
    @ApiResponse(responseCode = "204", description = "Serviço desativado.")
    @ApiResponse(responseCode = "401", description = "Autenticação necessária ou inválida.")
    @ApiResponse(responseCode = "403", description = "Usuário sem acesso ao serviço.")
    @ApiResponse(responseCode = "404", description = "Serviço inexistente.")
    @ApiResponse(responseCode = "409", description = "O serviço tem ordens abertas.")
    public void deactivate(@PathVariable @Positive Long id) {
        offerings.deactivate(id);
    }

    @GetMapping("/{id}/reviews")
    @Operation(summary = "Listar avaliações de um serviço", description = "Leitura pública para serviços visíveis. Ordenação por createdAt, rating ou id.")
    @ApiResponse(responseCode = "200", description = "Página de avaliações.")
    @ApiResponse(responseCode = "400", description = "Paginação inválida.")
    @ApiResponse(responseCode = "404", description = "Serviço inexistente ou invisível.")
    public RestPageResponse<ReviewResponse> listReviews(@PathVariable @Positive Long id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt,desc") String sort) {
        var pageable = Pagination.rest(page, size, sort, "createdAt", "rating", "id");
        return RestPageResponse.from(reviews.listPublicForService(id, pageable));
    }
}
