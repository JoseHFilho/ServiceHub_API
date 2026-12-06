package com.servicehub.model.dto;

import com.servicehub.validation.InputNormalizer;
import com.servicehub.validation.PlainText;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UserProfileDTO(
        @NotBlank(message = "O nome completo é obrigatório.")
        @Size(min = 2, max = 100, message = "O nome completo deve ter entre 2 e 100 caracteres.")
        @Pattern(regexp = "^[^<>\\p{Cntrl}]*$", message = "O nome completo contém caracteres não permitidos.")
        @Schema(example = "Maria Silva") String fullName,
        @Size(max = 20, message = "O telefone deve ter no máximo 20 caracteres.")
        @Schema(example = "62999990000") String phone,
        @Size(max = 2000, message = "A biografia deve ter no máximo 2000 caracteres.")
        @PlainText(allowMarkup = true, message = "Informe texto sem caracteres de controle.")
        @Schema(example = "Eletricista há 12 anos") String bio,
        @Size(max = 500, message = "A URL do avatar deve ter no máximo 500 caracteres.")
        @Schema(example = "https://example.com/maria.png") String avatarUrl
) {
    public UserProfileDTO {
        fullName = InputNormalizer.name(fullName);
        phone = InputNormalizer.text(phone);
        bio = InputNormalizer.text(bio);
        avatarUrl = InputNormalizer.text(avatarUrl);
    }
}
