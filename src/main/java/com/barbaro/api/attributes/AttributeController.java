package com.barbaro.api.attributes;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.barbaro.api.attributes.AttributeService.*;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Características y variantes")
public class AttributeController {
    private final AttributeService service;

    public AttributeController(AttributeService service) {
        this.service = service;
    }

    @GetMapping("/attributes")
    @PreAuthorize("hasAnyAuthority('PRODUCTS_VIEW','ATTRIBUTES_MANAGE')")
    public List<AttributeDto> list() {
        return service.list();
    }

    @PostMapping("/attributes")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ATTRIBUTES_MANAGE')")
    public AttributeDto create(@Valid @RequestBody AttributeRequest req) {
        return service.create(req);
    }

    @GetMapping("/attributes/{id}")
    @PreAuthorize("hasAnyAuthority('PRODUCTS_VIEW','ATTRIBUTES_MANAGE')")
    public AttributeDto get(@PathVariable Long id) {
        return service.get(id);
    }

    @PatchMapping("/attributes/{id}")
    @PreAuthorize("hasAuthority('ATTRIBUTES_MANAGE')")
    public AttributeDto update(@PathVariable Long id, @Valid @RequestBody AttributeRequest req) {
        return service.update(id, req);
    }

    @GetMapping("/attributes/{id}/options")
    @PreAuthorize("hasAnyAuthority('PRODUCTS_VIEW','ATTRIBUTES_MANAGE')")
    public List<OptionDto> options(@PathVariable Long id) {
        return service.listOptions(id);
    }

    @PostMapping("/attributes/{id}/options")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ATTRIBUTES_MANAGE')")
    public OptionDto createOption(@PathVariable Long id, @Valid @RequestBody OptionRequest req) {
        return service.createOption(id, req);
    }

    @PatchMapping("/attribute-options/{id}")
    @PreAuthorize("hasAuthority('ATTRIBUTES_MANAGE')")
    public OptionDto updateOption(@PathVariable Long id, @Valid @RequestBody OptionRequest req) {
        return service.updateOption(id, req);
    }
}
