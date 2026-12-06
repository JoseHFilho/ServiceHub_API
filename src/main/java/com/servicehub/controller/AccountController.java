package com.servicehub.controller;

import com.servicehub.model.UserRole;
import com.servicehub.model.dto.RestPageResponse;
import com.servicehub.model.dto.UserProfileDTO;
import com.servicehub.model.dto.UserResponse;
import com.servicehub.service.RoleAdministrationService;
import com.servicehub.service.UserService;
import com.servicehub.validation.BooleanValueDeserializer;
import com.servicehub.validation.Pagination;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.annotation.JsonDeserialize;

@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "Usuários")
@ApiResponse(responseCode = "401", description = "Token ausente ou inválido")
@ApiResponse(responseCode = "403", description = "Conta sem permissão para a operação")
public class AccountController {
    private final UserService users;
    private final RoleAdministrationService administration;

    public AccountController(UserService users, RoleAdministrationService administration) {
        this.users = users;
        this.administration = administration;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Listar contas", description = "Disponível para ADMIN. O tamanho da página é limitado a 100.")
    @ApiResponse(responseCode = "200", description = "Página de contas")
    @ApiResponse(responseCode = "400", description = "Paginação ou ordenação inválida")
    public RestPageResponse<UserResponse> list(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size, @RequestParam(defaultValue = "createdAt,desc") String sort) {
        var pageable = Pagination.rest(page, size, sort, "id", "fullName", "email", "role", "active", "createdAt", "updatedAt");
        return RestPageResponse.from(users.findAll(pageable).map(UserResponse::from));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@access.canAccessUser(#id)")
    @Operation(summary = "Consultar perfil pelo ID", description = "Disponível para o titular ou ADMIN, que também pode consultar contas inativas.")
    @ApiResponse(responseCode = "200", description = "Perfil encontrado")
    @ApiResponse(responseCode = "404", description = "Conta inexistente")
    public UserResponse find(@PathVariable @Positive Long id) {
        return UserResponse.from(users.findProfile(id));
    }

    @PutMapping("/{id}")
    @PreAuthorize("@access.canAccessUser(#id)")
    @Operation(summary = "Atualizar perfil", description = "Atualiza nome, telefone, biografia e avatar. Campos opcionais omitidos são removidos.")
    @ApiResponse(responseCode = "200", description = "Perfil atualizado")
    @ApiResponse(responseCode = "400", description = "Dados de perfil inválidos")
    @ApiResponse(responseCode = "404", description = "Conta inexistente")
    public UserResponse update(@PathVariable @Positive Long id, @Valid @RequestBody UserProfileDTO input) {
        return UserResponse.from(users.updateProfile(id, input));
    }

    @PatchMapping("/{id}/role")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Alterar o papel de uma conta", description = "Disponível para ADMIN. A operação preserva o histórico de ordens.")
    @ApiResponse(responseCode = "200", description = "Papel atualizado")
    @ApiResponse(responseCode = "400", description = "Papel inválido")
    @ApiResponse(responseCode = "404", description = "Conta inexistente")
    @ApiResponse(responseCode = "409", description = "A conta tem ordens abertas ou pertence ao administrador autenticado")
    public UserResponse role(@PathVariable @Positive Long id, @Valid @RequestBody RoleChange input) {
        return UserResponse.from(administration.changeRole(id, input.role()));
    }

    @PatchMapping("/{id}/active")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Ativar ou desativar uma conta", description = "A desativação desativa os serviços da conta e invalida seus tokens.")
    @ApiResponse(responseCode = "200", description = "Ativação atualizada")
    @ApiResponse(responseCode = "400", description = "Dados de ativação inválidos")
    @ApiResponse(responseCode = "404", description = "Conta inexistente")
    @ApiResponse(responseCode = "409", description = "Ordens abertas ou tentativa de desativação da própria conta ADMIN")
    public UserResponse active(@PathVariable @Positive Long id, @Valid @RequestBody ActivationChange input) {
        return UserResponse.from(administration.setActive(id, input.active()));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Excluir logicamente uma conta", description = "Desativa a conta e seus serviços preservando o histórico.")
    @ApiResponse(responseCode = "204", description = "Conta desativada")
    @ApiResponse(responseCode = "404", description = "Conta inexistente ou já desativada")
    @ApiResponse(responseCode = "409", description = "Ordens abertas ou tentativa de desativação da própria conta ADMIN")
    public void delete(@PathVariable @Positive Long id) {
        administration.deleteUser(id);
    }

    public record RoleChange(@NotNull(message = "O papel é obrigatório.") @Schema(example = "PROVIDER") UserRole role) { }

    public record ActivationChange(
            @NotNull(message = "O campo active é obrigatório.")
            @JsonDeserialize(using = BooleanValueDeserializer.class)
            @Schema(example = "false") Boolean active) { }
}
