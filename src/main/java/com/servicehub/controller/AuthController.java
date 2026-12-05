package com.servicehub.controller;

import com.servicehub.model.dto.LoginRequest;
import com.servicehub.model.dto.TokenResponse;
import com.servicehub.model.dto.UserRegistrationDTO;
import com.servicehub.model.dto.UserResponse;
import com.servicehub.service.AuthService;
import com.servicehub.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@Tag(name = "Autenticação")
public class AuthController {
    private final AuthService auth;
    private final UserService users;

    public AuthController(AuthService auth, UserService users) {
        this.auth = auth;
        this.users = users;
    }

    @PostMapping("/api/v1/auth/register")
    @Operation(summary = "Cadastrar uma conta", description = "Aceita CLIENT ou PROVIDER. O e-mail é normalizado e a senha é protegida com BCrypt.")
    @ApiResponse(responseCode = "201", description = "Conta cadastrada")
    @ApiResponse(responseCode = "400", description = "Dados de cadastro inválidos")
    @ApiResponse(responseCode = "409", description = "E-mail já cadastrado")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody UserRegistrationDTO request) {
        var user = UserResponse.from(users.register(request));
        return ResponseEntity.created(URI.create("/api/v1/users/" + user.id())).body(user);
    }

    @PostMapping({"/api/auth/login", "/api/v1/auth/login"})
    @Operation(summary = "Autenticar e obter JWT", description = "Valida e-mail e senha da conta ativa. Retorna JWT assinado para Authorization: Bearer. Credenciais inválidas recebem resposta genérica, sem identificar contas existentes.")
    @ApiResponse(responseCode = "200", description = "JWT emitido; resposta não deve ser armazenada em cache")
    @ApiResponse(responseCode = "400", description = "Dados de login inválidos")
    @ApiResponse(responseCode = "401", description = "Credenciais inválidas ou conta indisponível")
    @ApiResponse(responseCode = "403", description = "Acesso negado por uma política de autorização")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Pragma", "no-cache").body(auth.login(request));
    }

    @GetMapping("/api/v1/auth/me")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Consultar a própria conta", description = "Retorna o perfil vinculado ao token Bearer autenticado.")
    @ApiResponse(responseCode = "200", description = "Conta autenticada")
    @ApiResponse(responseCode = "401", description = "Token ausente ou inválido")
    public UserResponse me() {
        return UserResponse.from(users.findCurrentUser());
    }
}
