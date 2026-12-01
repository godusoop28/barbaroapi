package com.barbaro.api.settings;

import com.barbaro.api.files.FileService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.List;

public final class SettingsDtos {
    private SettingsDtos() {}

    public record CompanyDto(String tradeName, String legalName, String phone, String email, String address, String rfc,
                             String taxInfo, String website, FileService.FileDto logo, Long version) {}

    public record CompanyRequest(@NotBlank(message = "Escribe el nombre comercial.") @Size(max = 150) String tradeName,
                                 @Size(max = 200) String legalName, @Size(max = 40) String phone,
                                 @Email(message = "Correo no válido.") @Size(max = 180) String email,
                                 @Size(max = 400) String address, @Size(max = 13) String rfc, @Size(max = 500) String taxInfo,
                                 @Size(max = 200) String website, Long logoFileId, Long version) {}

    /** markupStrategy/markupPercent sólo se incluyen para usuarios con COSTS_VIEW o SETTINGS_MANAGE. */
    public record CommercialDto(String currency, BigDecimal taxRate, String markupStrategy, BigDecimal markupPercent,
                                Boolean markupConfigured, BigDecimal maxDiscountPercent, int quotationValidityDays,
                                BigDecimal advancePercent, Integer defaultManufacturingDays, boolean allowCustomerCredit,
                                boolean freightTaxable, String timezone, Long version) {}

    public record CommercialRequest(
            @NotNull @DecimalMin(value = "0", message = "El IVA no puede ser negativo.") @DecimalMax(value = "99.9999") BigDecimal taxRate,
            @Pattern(regexp = "MARKUP_ON_COST|MARGIN_ON_SALE", message = "Estrategia no válida.") String markupStrategy,
            @DecimalMin("0") @DecimalMax("1000") BigDecimal markupPercent,
            @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal maxDiscountPercent,
            @NotNull @Min(1) @Max(365) Integer quotationValidityDays,
            @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal advancePercent,
            @Min(0) @Max(730) Integer defaultManufacturingDays,
            boolean allowCustomerCredit,
            boolean freightTaxable,
            Long version) {}

    public record TermDto(Long id, String title, String body, int sortOrder, boolean active) {}

    public record TermRequest(Long id, @NotBlank(message = "Escribe el título.") @Size(max = 120) String title,
                              @NotBlank(message = "Escribe el texto.") @Size(max = 3000) String body, boolean active) {}

    public record DocumentTemplatesDto(String quotationPrefix, int quotationPadding, long quotationNext,
                                       String orderPrefix, int orderPadding, long orderNext,
                                       String footerNote, List<TermDto> terms) {}

    public record DocumentTemplatesRequest(
            @Pattern(regexp = "^[A-Z0-9]{2,10}$", message = "Usa de 2 a 10 letras mayúsculas o números.") String quotationPrefix,
            @Min(1) @Max(10) Integer quotationPadding,
            Long quotationNext,
            @Pattern(regexp = "^[A-Z0-9]{2,10}$", message = "Usa de 2 a 10 letras mayúsculas o números.") String orderPrefix,
            @Min(1) @Max(10) Integer orderPadding,
            Long orderNext,
            @Size(max = 500) String footerNote,
            @Valid List<TermRequest> terms) {}

    public record UnitDto(String code, String name, String symbol, boolean active) {}
}
