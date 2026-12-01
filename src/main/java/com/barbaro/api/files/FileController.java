package com.barbaro.api.files;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

@RestController
@RequestMapping("/api/v1/files")
@Tag(name = "Archivos")
public class FileController {
    private final FileService service;

    public FileController(FileService service) {
        this.service = service;
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Subir archivo (imagen de catálogo, logotipo o comprobante privado)")
    public FileService.FileDto upload(@RequestPart("file") MultipartFile file, @RequestParam StoredFile.Purpose purpose) {
        return service.upload(file, purpose);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Metadatos del archivo")
    public FileService.FileDto get(@PathVariable Long id) {
        return FileService.toDto(service.getAuthorized(id));
    }

    @GetMapping("/{id}/content")
    @Operation(summary = "Contenido del archivo (comprobantes sólo para usuarios autorizados)")
    public ResponseEntity<byte[]> content(@PathVariable Long id, @RequestParam(defaultValue = "false") boolean download) {
        StoredFile f = service.getAuthorized(id);
        byte[] bytes = service.content(f);
        boolean isPrivate = f.getVisibility() == StoredFile.Visibility.PRIVATE;
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(f.getContentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.builder(download ? "attachment" : "inline")
                        .filename(f.getOriginalName(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(isPrivate ? CacheControl.noStore() : CacheControl.maxAge(Duration.ofHours(12)).cachePrivate())
                .body(bytes);
    }
}
