package com.barbaro.api.settings;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.barbaro.api.settings.SettingsDtos.*;

@RestController
@RequestMapping("/api/v1/settings")
@Tag(name = "Configuración")
public class SettingsController {
    private final SettingsService service;
    private final JdbcTemplate jdbc;

    public SettingsController(SettingsService service, JdbcTemplate jdbc) {
        this.service = service;
        this.jdbc = jdbc;
    }

    @GetMapping("/company")
    @Operation(summary = "Identidad de la empresa")
    public CompanyDto company() {
        return service.company();
    }

    @PatchMapping("/company")
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public CompanyDto updateCompany(@Valid @RequestBody CompanyRequest req) {
        return service.updateCompany(req);
    }

    @GetMapping("/commercial")
    @Operation(summary = "Configuración comercial (la estrategia de margen sólo se muestra con permiso de costos)")
    public CommercialDto commercial() {
        return service.commercial();
    }

    @PatchMapping("/commercial")
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public CommercialDto updateCommercial(@Valid @RequestBody CommercialRequest req) {
        return service.updateCommercial(req);
    }

    @GetMapping("/document-templates")
    @PreAuthorize("hasAnyAuthority('SETTINGS_MANAGE','QUOTATIONS_VIEW')")
    public DocumentTemplatesDto documentTemplates() {
        return service.documentTemplates();
    }

    @PatchMapping("/document-templates")
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public DocumentTemplatesDto updateDocumentTemplates(@Valid @RequestBody DocumentTemplatesRequest req) {
        return service.updateDocumentTemplates(req);
    }

    @GetMapping("/units")
    @Operation(summary = "Unidades de medida")
    public List<UnitDto> units() {
        return jdbc.query("select code, name, symbol, active from measurement_units order by sort_order, code",
                (rs, i) -> new UnitDto(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBoolean(4)));
    }

    public record UnitRequest(@jakarta.validation.constraints.Pattern(regexp = "^[A-Z0-9]{1,10}$", message = "Código no válido.") String code,
                              @jakarta.validation.constraints.NotBlank String name,
                              @jakarta.validation.constraints.NotBlank String symbol) {}

    @PostMapping("/units")
    @PreAuthorize("hasAnyAuthority('SETTINGS_MANAGE','MATERIALS_MANAGE')")
    @Operation(summary = "Agregar unidad de medida")
    public List<UnitDto> addUnit(@Valid @RequestBody UnitRequest req) {
        Integer exists = jdbc.queryForObject("select count(*) from measurement_units where code = ?", Integer.class, req.code());
        if (exists != null && exists > 0) throw com.barbaro.api.common.ApiException.field("code", "Ya existe una unidad con ese código.");
        jdbc.update("insert into measurement_units (code, name, symbol, sort_order) values (?, ?, ?, 100)", req.code(), req.name().trim(), req.symbol().trim());
        return units();
    }
}
