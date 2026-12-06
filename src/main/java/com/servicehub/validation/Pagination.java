package com.servicehub.validation;

import java.util.Arrays;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Shared boundary validation before either transport reaches JPA's integer offset. */
public final class Pagination {
    public static final String INVALID = "Paginação inválida. Use página a partir de zero, tamanho entre 1 e 100 e offset permitido.";
    private Pagination() { }
    public static Pageable page(int page, int size) {
        return page(page, size, Sort.by("id"));
    }

    public static Pageable rest(int page, int size, String sort, String... allowedProperties) {
        String[] parts = sort.split(",", -1);
        if (parts.length != 2 || !Arrays.asList(allowedProperties).contains(parts[0])) {
            throw new IllegalArgumentException("Ordenação inválida. Informe um campo permitido e asc ou desc.");
        }
        Sort.Direction direction = Sort.Direction.fromOptionalString(parts[1])
                .orElseThrow(() -> new IllegalArgumentException("A direção da ordenação deve ser asc ou desc."));
        Sort order = Sort.by(direction, parts[0]);
        if (!"id".equals(parts[0])) {
            order = order.and(Sort.by(direction, "id"));
        }
        return page(page, Math.min(size, 100), order);
    }

    private static Pageable page(int page, int size, Sort sort) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(INVALID);
        }
        return PageRequest.of(page, size, sort);
    }
}
