package com.barbaro.api.imports;

import com.barbaro.api.common.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Locale;

@RestController
@RequestMapping("/api/v1/imports")
@Tag(name = "Importación de datos")
@PreAuthorize("hasAuthority('IMPORTS_MANAGE')")
public class ImportController {
    private static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private final ImportService service;

    public ImportController(ImportService service) {
        this.service = service;
    }

    public record ConfirmRequest(@NotNull Long jobId) {}

    @GetMapping("/templates/{type}")
    @Operation(summary = "Descargar plantilla Excel")
    public ResponseEntity<byte[]> template(@PathVariable ImportJob.Type type) {
        return ResponseEntity.ok().contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("Plantilla_" + type.name().toLowerCase(Locale.ROOT) + ".xlsx").build().toString())
                .body(service.template(type));
    }

    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Validar archivo y mostrar vista previa (no guarda registros)")
    public ImportService.JobDto preview(@RequestPart("file") MultipartFile file, @RequestParam ImportJob.Type type,
                                        @RequestParam(defaultValue = "CREATE_ONLY") ImportJob.Mode mode) {
        return service.preview(file, type, mode);
    }

    @PostMapping("/confirm")
    @Operation(summary = "Confirmar y ejecutar una importación previamente revisada")
    public ImportService.JobDto confirm(@RequestBody ConfirmRequest req) {
        return service.confirm(req.jobId());
    }

    @GetMapping
    public PageResponse<ImportService.JobDto> list(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return service.list(page, size);
    }

    @GetMapping("/{id}")
    public ImportService.JobDto get(@PathVariable Long id) {
        return service.get(id);
    }

    @GetMapping("/{id}/errors")
    public List<ImportService.RowError> errors(@PathVariable Long id) {
        return service.errors(id);
    }

    @GetMapping("/{id}/errors/report")
    @Operation(summary = "Descargar reporte de errores en Excel")
    public ResponseEntity<byte[]> errorReport(@PathVariable Long id) {
        return ResponseEntity.ok().contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("Errores_importacion_" + id + ".xlsx").build().toString())
                .body(service.errorReport(id));
    }
}
