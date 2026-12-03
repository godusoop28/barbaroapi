package com.barbaro.api.documents;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Snapshot histórico de una partida (cotización o pedido): medidas originales y solicitadas, factor de ajuste,
 * costo de referencia/ajustado y textos comerciales. Se copia íntegro de la cotización al pedido y nunca
 * modifica el producto base.
 */
@Embeddable
@Getter
@Setter
public class LineSnapshot {
    @Column(name = "custom_dimensions", nullable = false)
    private boolean customDimensions;
    @Column(name = "dimension_unit")
    private String dimensionUnit;
    @Column(name = "original_length")
    private BigDecimal originalLength;
    @Column(name = "original_width")
    private BigDecimal originalWidth;
    @Column(name = "original_height")
    private BigDecimal originalHeight;
    @Column(name = "original_diameter")
    private BigDecimal originalDiameter;
    @Column(name = "requested_length")
    private BigDecimal requestedLength;
    @Column(name = "requested_width")
    private BigDecimal requestedWidth;
    @Column(name = "requested_height")
    private BigDecimal requestedHeight;
    @Column(name = "requested_diameter")
    private BigDecimal requestedDiameter;
    @Column(name = "reference_dimension")
    private String referenceDimension;
    @Column(name = "original_measure")
    private BigDecimal originalMeasure;
    @Column(name = "requested_measure")
    private BigDecimal requestedMeasure;
    @Column(name = "adjustment_factor")
    private BigDecimal adjustmentFactor;
    @Column(name = "adjustment_method")
    private String adjustmentMethod;
    @Column(name = "reference_cost")
    private BigDecimal referenceCost;
    @Column(name = "reference_cost_source")
    private String referenceCostSource;
    @Column(name = "adjusted_cost")
    private BigDecimal adjustedCost;
    @Column(name = "calculated_at")
    private Instant calculatedAt;
    @Column(name = "original_dimensions_text")
    private String originalDimensionsText;
    @Column(name = "materials_text")
    private String materialsText;
    @Column(name = "manufacturing_time_text")
    private String manufacturingTimeText;

    public LineSnapshot copy() {
        LineSnapshot s = new LineSnapshot();
        s.customDimensions = customDimensions;
        s.dimensionUnit = dimensionUnit;
        s.originalLength = originalLength;
        s.originalWidth = originalWidth;
        s.originalHeight = originalHeight;
        s.originalDiameter = originalDiameter;
        s.requestedLength = requestedLength;
        s.requestedWidth = requestedWidth;
        s.requestedHeight = requestedHeight;
        s.requestedDiameter = requestedDiameter;
        s.referenceDimension = referenceDimension;
        s.originalMeasure = originalMeasure;
        s.requestedMeasure = requestedMeasure;
        s.adjustmentFactor = adjustmentFactor;
        s.adjustmentMethod = adjustmentMethod;
        s.referenceCost = referenceCost;
        s.referenceCostSource = referenceCostSource;
        s.adjustedCost = adjustedCost;
        s.calculatedAt = calculatedAt;
        s.originalDimensionsText = originalDimensionsText;
        s.materialsText = materialsText;
        s.manufacturingTimeText = manufacturingTimeText;
        return s;
    }
}
