package com.barbaro.api.imports;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "import_jobs")
@Getter
@Setter
public class ImportJob {
    public enum Type { PRODUCTS, CATEGORIES, MATERIALS, CUSTOMERS, SUPPLIERS }
    public enum Status { PREVIEW, COMPLETED, FAILED, EXPIRED }
    public enum Mode { CREATE_ONLY, CREATE_AND_UPDATE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Enumerated(EnumType.STRING)
    @Column(name = "import_type", nullable = false)
    private Type importType;
    @Column(name = "file_name", nullable = false)
    private String fileName;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    @Enumerated(EnumType.STRING)
    @Column(name = "update_mode", nullable = false)
    private Mode updateMode;
    @Column(name = "total_rows", nullable = false)
    private int totalRows;
    @Column(name = "new_rows", nullable = false)
    private int newRows;
    @Column(name = "update_rows", nullable = false)
    private int updateRows;
    @Column(name = "error_rows", nullable = false)
    private int errorRows;
    @Column(name = "created_count", nullable = false)
    private int createdCount;
    @Column(name = "updated_count", nullable = false)
    private int updatedCount;
    @Column(name = "skipped_count", nullable = false)
    private int skippedCount;
    private String payload;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "confirmed_at")
    private Instant confirmedAt;
}
