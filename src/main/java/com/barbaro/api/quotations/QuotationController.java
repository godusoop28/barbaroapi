package com.barbaro.api.quotations;

import com.barbaro.api.common.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Set;

import static com.barbaro.api.quotations.QuotationDtos.*;

@RestController
@RequestMapping("/api/v1/quotations")
@Tag(name = "Cotizaciones")
public class QuotationController {
    private final QuotationService service;
    private final com.barbaro.api.documents.DocumentPdfService pdf;

    public QuotationController(QuotationService service, com.barbaro.api.documents.DocumentPdfService pdf) {
        this.service = service;
        this.pdf = pdf;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('QUOTATIONS_VIEW')")
    @Operation(summary = "Buscar cotizaciones por folio o cliente, estado y fechas")
    public PageResponse<QuotationListItem> list(@RequestParam(required = false) String q, @RequestParam(required = false) Long customerId,
                                                @RequestParam(required = false) Set<Quotation.Status> status,
                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
                                                @RequestParam(required = false) String sort) {
        return service.list(q, customerId, status, from, to, page, size, sort);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('QUOTATIONS_CREATE')")
    @Operation(summary = "Crear cotización en borrador")
    public QuotationDetail create(@Valid @RequestBody QuotationRequest req) {
        return service.create(req);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('QUOTATIONS_VIEW')")
    public QuotationDetail get(@PathVariable Long id) {
        return service.get(id);
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('QUOTATIONS_UPDATE')")
    @Operation(summary = "Editar un borrador (las emitidas requieren revisión)")
    public QuotationDetail update(@PathVariable Long id, @Valid @RequestBody QuotationRequest req) {
        return service.update(id, req);
    }

    @PostMapping("/{id}/refresh-prices")
    @PreAuthorize("hasAuthority('QUOTATIONS_UPDATE')")
    @Operation(summary = "Recalcular precios de un borrador e informar los cambios")
    public RefreshResult refresh(@PathVariable Long id) {
        return service.refreshPrices(id);
    }

    @PostMapping("/{id}/duplicate")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('QUOTATIONS_CREATE')")
    public QuotationDetail duplicate(@PathVariable Long id) {
        return service.duplicate(id);
    }

    @PostMapping("/{id}/issue")
    @PreAuthorize("hasAuthority('QUOTATIONS_SEND')")
    @Operation(summary = "Emitir cotización (congela condiciones y precios)")
    public QuotationDetail issue(@PathVariable Long id) {
        return service.issue(id);
    }

    @PostMapping("/{id}/revision")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('QUOTATIONS_CREATE')")
    @Operation(summary = "Crear una revisión identificable de una cotización emitida")
    public QuotationDetail revision(@PathVariable Long id) {
        return service.revision(id);
    }

    @PostMapping("/{id}/status")
    @PreAuthorize("hasAnyAuthority('QUOTATIONS_SEND','QUOTATIONS_ACCEPT')")
    @Operation(summary = "Marcar como enviada, aceptada, rechazada, vencida o cancelada")
    public QuotationDetail status(@PathVariable Long id, @Valid @RequestBody StatusRequest req) {
        return service.changeStatus(id, req);
    }

    @PostMapping("/{id}/convert-to-order")
    @PreAuthorize("hasAuthority('QUOTATIONS_ACCEPT')")
    @Operation(summary = "CONVERTIR EN PEDIDO: realiza las transiciones necesarias y crea el pedido una sola vez (idempotente)")
    public ConvertResult convert(@PathVariable Long id) {
        return service.convertToOrder(id);
    }

    @PutMapping("/{id}/pdf-options")
    @PreAuthorize("hasAuthority('QUOTATIONS_VIEW')")
    @Operation(summary = "Guardar los elementos visibles del PDF de la cotización")
    public QuotationDetail pdfOptions(@PathVariable Long id, @RequestBody com.barbaro.api.documents.PdfOptions options) {
        return service.updatePdfOptions(id, options);
    }

    @PostMapping("/{id}/pdf-preview")
    @PreAuthorize("hasAuthority('QUOTATIONS_VIEW')")
    @Operation(summary = "Vista previa del PDF con opciones sin guardarlas")
    public ResponseEntity<byte[]> pdfPreview(@PathVariable Long id, @RequestBody com.barbaro.api.documents.PdfOptions options) {
        return com.barbaro.api.documents.DocumentPdfService.response(pdf.quotation(id, options), false);
    }

    @GetMapping("/{id}/pdf")
    @PreAuthorize("hasAuthority('QUOTATIONS_VIEW')")
    @Operation(summary = "Descargar la cotización en PDF (sin información de costos)")
    public ResponseEntity<byte[]> pdf(@PathVariable Long id, @RequestParam(defaultValue = "true") boolean download) {
        return com.barbaro.api.documents.DocumentPdfService.response(pdf.quotation(id, null), download);
    }
}
