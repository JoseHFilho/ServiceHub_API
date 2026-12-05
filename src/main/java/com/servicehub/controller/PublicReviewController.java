package com.servicehub.controller;

import com.servicehub.model.dto.ReviewResponse;
import com.servicehub.service.ReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reviews")
@Tag(name = "Avaliações v1")
public class PublicReviewController {
    private final ReviewService reviews;

    public PublicReviewController(ReviewService reviews) {
        this.reviews = reviews;
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consultar avaliação pública", description = "Retorna a nota, o comentário e o nome do avaliador de uma ordem concluída.")
    @ApiResponse(responseCode = "200", description = "Avaliação publicada.")
    @ApiResponse(responseCode = "404", description = "Avaliação inexistente.")
    public ReviewResponse get(@PathVariable @Positive Long id) {
        return reviews.getPublic(id);
    }
}
