package com.servicehub.model.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.servicehub.validation.InputNormalizer;
import com.servicehub.validation.Utf8Size;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UserRegistrationDTO(
        @NotBlank(message = "O nome completo é obrigatório.")
        @Size(min = 2, max = 100, message = "O nome completo deve ter entre 2 e 100 caracteres.")
        @Pattern(regexp = "^[^<>\\p{Cntrl}]*$", message = "O nome completo contém caracteres não permitidos.")
        @Schema(example = "Maria Silva") String fullName,
        @NotBlank(message = "O e-mail é obrigatório.") @Email(message = "Informe um e-mail válido.")
        @Size(max = 255, message = "O e-mail deve ter no máximo 255 caracteres.")
        @Pattern(regexp = "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$", message = "Informe um e-mail válido.")
        @Schema(example = "maria@servicehub.com", format = "email") String email,
        @NotBlank(message = "A senha é obrigatória.")
        @Size(min = 8, max = 72, message = "A senha deve ter entre 8 e 72 caracteres.")
        @Utf8Size
        @Pattern(regexp = "^(?=.*[A-Z])(?=.*[0-9]).+$", message = "A senha deve conter uma letra maiúscula e um número.")
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @Schema(example = "Senha123", format = "password", accessMode = Schema.AccessMode.WRITE_ONLY) String password,
        @NotNull(message = "O papel é obrigatório.") @Schema(example = "CLIENT") RegistrationRole role
) {
    public enum RegistrationRole { CLIENT, PROVIDER }

    public UserRegistrationDTO {
        fullName = InputNormalizer.name(fullName);
        email = InputNormalizer.email(email);
    }

    @Override
    public String toString() {
        return "UserRegistrationDTO[dados de cadastro protegidos]";
    }
}
