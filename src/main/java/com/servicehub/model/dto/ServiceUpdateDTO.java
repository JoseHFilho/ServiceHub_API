package com.servicehub.model.dto;

import com.servicehub.model.ServiceCategory;
import com.servicehub.validation.BooleanValueDeserializer;
import com.servicehub.validation.InputNormalizer;
import com.servicehub.validation.PlainText;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import tools.jackson.databind.annotation.JsonDeserialize;

public record ServiceUpdateDTO(
        @NotBlank(message = "Informe o título.") @Size(min = 3, max = 150, message = "O título deve ter de 3 a 150 caracteres.")
        @PlainText @Schema(example = "Limpeza residencial") String title,
        @Size(max = 2000, message = "A descrição deve ter até 2000 caracteres.")
        @PlainText(allowMarkup = true, message = "Informe texto sem caracteres de controle.") String description,
        @NotNull(message = "Informe o preço.") @Positive(message = "O preço deve ser maior que zero.")
        @Digits(integer = 8, fraction = 2, message = "Use até oito dígitos inteiros e duas casas decimais.")
        @Schema(example = "150.00") BigDecimal price,
        @NotNull(message = "Informe a categoria.") @Schema(example = "LIMPEZA") ServiceCategory category,
        @JsonDeserialize(using = BooleanValueDeserializer.class) @Schema(example = "true") Boolean active
) {
    public ServiceUpdateDTO {
        title = InputNormalizer.name(title);
        description = InputNormalizer.text(description);
    }

    public ServiceWriteDTO details() {
        return new ServiceWriteDTO(title, description, price, category);
    }
}
