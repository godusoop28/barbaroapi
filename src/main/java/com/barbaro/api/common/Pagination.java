package com.barbaro.api.common;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Set;

/** Construye paginación segura: tamaño máximo y campos de orden permitidos (lista blanca). */
public final class Pagination {
    private Pagination() {}

    public static Pageable of(Integer page, Integer size, String sort, Set<String> allowed, String defaultSort) {
        int p = page == null || page < 0 ? 0 : page;
        int s = size == null || size < 1 ? 20 : Math.min(size, 100);
        String sortExpr = (sort == null || sort.isBlank()) ? defaultSort : sort;
        String[] parts = sortExpr.split(",");
        String field = parts[0].trim();
        if (!allowed.contains(field)) {
            parts = defaultSort.split(",");
            field = parts[0].trim();
        }
        Sort.Direction dir = parts.length > 1 && parts[1].trim().equalsIgnoreCase("desc") ? Sort.Direction.DESC : Sort.Direction.ASC;
        return PageRequest.of(p, s, Sort.by(dir, field).and(Sort.by(Sort.Direction.DESC, "id")));
    }
}
