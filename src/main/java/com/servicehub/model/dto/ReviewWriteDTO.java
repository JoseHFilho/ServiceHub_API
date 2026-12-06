package com.servicehub.model.dto;

import com.servicehub.validation.InputNormalizer;
import com.servicehub.validation.PlainText;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ReviewWriteDTO(
        @NotNull @Min(1) @Max(5) @Schema(example = "5") Integer rating,
        @Size(max = 1000) @PlainText(allowMarkup = true, message = "Informe texto sem caracteres de controle.")
        @Schema(example = "Serviço realizado conforme combinado.") String comment
) {
    public ReviewWriteDTO {
        comment = InputNormalizer.text(comment);
    }
}
