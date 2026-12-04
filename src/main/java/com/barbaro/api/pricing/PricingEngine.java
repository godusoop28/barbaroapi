package com.barbaro.api.pricing;

import com.barbaro.api.common.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

import static com.barbaro.api.pricing.PricingModel.*;

/**
 * Motor de costos y precios. Función pura: no consulta base de datos ni ejecuta fórmulas arbitrarias.
 *
 * <h3>Secuencia (docs/MOTOR_PRECIOS.md)</h3>
 * <ol>
 *   <li>Importe de cada material de la composición: cantidad × precio autorizado, con la regla del material
 *       (cada regla tiene una base explícita; un material nunca se cuenta dos veces).</li>
 *   <li>Costo de referencia: suma de materiales, o costo confirmado por el proveedor si el producto lo indica
 *       (nunca se suman ambos: representan la misma fabricación).</li>
 *   <li>Medidas personalizadas (opcional): factor = medida solicitada / medida original.
 *       <ul>
 *         <li>A · Proporcional: costo = costo de referencia × medida solicitada / medida original (regla de tres).</li>
 *         <li>B · Por componentes: cantidades escalables × factor (lineal o de superficie), fijas sin cambio;
 *             se recalculan los importes. El factor NO se vuelve a aplicar al total.</li>
 *       </ul></li>
 *   <li>Costo de fabricación.</li>
 *   <li>Embalaje y flete del producto según su modalidad (sin ajuste por medidas).</li>
 *   <li>Costo total y precio de venta (incremento sobre costo o margen sobre venta).</li>
 *   <li>Cantidad, descuento autorizado, IVA (interruptor) e importe final.</li>
 * </ol>
 */
@Component
public class PricingEngine {

    private static final int FACTOR_SCALE = 10;
    private static final Map<String, BigDecimal> TO_METERS = Map.of(
            "mm", new BigDecimal("0.001"), "cm", new BigDecimal("0.01"), "m", BigDecimal.ONE, "in", new BigDecimal("0.0254"));

    public PricingResult calculate(PricingInput in) {
        List<Issue> errors = new ArrayList<>();
        List<Issue> warnings = new ArrayList<>();
        List<Step> steps = new ArrayList<>();
        ProductData p = in.product();
        int qty = Math.max(in.quantity(), 1);
        CustomConfig cfg = p.custom() == null
                ? new CustomConfig(false, null, AdjustmentMethod.PROPORTIONAL, ReferenceSource.MATERIALS, null, null, null)
                : p.custom();
        boolean supplierSource = cfg.enabled() && cfg.source() == ReferenceSource.SUPPLIER;
        List<MaterialLine> lines = in.materials() == null ? List.of() : in.materials();

        // ---- 1. Materiales a las medidas originales
        // Con costo de proveedor como referencia, los materiales son informativos: sus faltantes no bloquean.
        List<Issue> materialIssues = supplierSource ? warnings : errors;
        List<MaterialResult> baseMaterials = evaluate(lines, BigDecimal.ONE, BigDecimal.ONE, materialIssues);
        BigDecimal materialsCost = sum(baseMaterials);

        // ---- 2. Costo de referencia
        BigDecimal referenceCost;
        if (supplierSource) {
            if (!Money.isPositive(cfg.supplierReferenceCost())) {
                errors.add(new Issue("MISSING_SUPPLIER_COST", "Falta el costo confirmado por el proveedor para la medida original de " + p.code() + ".", null));
                referenceCost = BigDecimal.ZERO;
            } else {
                referenceCost = Money.internal(cfg.supplierReferenceCost());
            }
        } else {
            if (lines.isEmpty()) {
                errors.add(new Issue("NO_COMPOSITION", "El producto " + p.code() + " no tiene materiales configurados. Selecciónalos en su ficha para calcular el costo.", null));
            }
            referenceCost = materialsCost;
        }

        // ---- 3. Medidas personalizadas
        CustomResult custom = null;
        List<MaterialResult> shownMaterials = baseMaterials;
        BigDecimal manufacturing = referenceCost;
        if (in.custom() != null) {
            Adjusted adj = adjust(in.custom(), p, cfg, lines, referenceCost, supplierSource, errors, materialIssues);
            if (adj != null) {
                custom = adj.result;
                manufacturing = adj.result.adjustedCost();
                if (adj.materials != null) shownMaterials = adj.materials;
            }
        }

        if (!supplierSource || custom == null || custom.method() == AdjustmentMethod.BY_COMPONENTS) {
            for (MaterialResult m : shownMaterials) {
                if (m.pending()) continue;
                if (m.costBasis() == CostBasis.PER_PRODUCT) {
                    steps.add(new Step("COST", m.name(), m.ruleDescription(), Money.money(m.amount())));
                    continue;
                }
                steps.add(new Step("COST", m.name(), qtyText(m.quantity()) + " " + m.unitCode() + " × $" + Money.money(m.unitPrice()).toPlainString()
                        + (m.ruleDescription() == null ? "" : " · " + m.ruleDescription()), Money.money(m.amount())));
            }
        }
        if (supplierSource) {
            steps.add(new Step("COST", "Costo confirmado por el proveedor (medida original)", null, Money.money(referenceCost)));
        }
        if (custom != null) {
            steps.add(new Step("COST", "Costo de referencia", custom.originalMeasure().stripTrailingZeros().toPlainString() + " " + custom.unit(),
                    Money.money(custom.referenceCost())));
            steps.add(new Step("INFO", "Factor de ajuste", custom.requestedMeasure().stripTrailingZeros().toPlainString() + " ÷ "
                    + custom.originalMeasure().stripTrailingZeros().toPlainString() + " = "
                    + custom.factor().setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString(), null));
            steps.add(new Step("COST", "Costo estimado por medidas especiales",
                    custom.method() == AdjustmentMethod.PROPORTIONAL ? "Ajuste proporcional (regla de tres)" : "Ajuste por componentes escalables",
                    Money.money(custom.adjustedCost())));
        }
        manufacturing = Money.internal(manufacturing);
        steps.add(new Step("COST", "Costo de fabricación", null, Money.money(manufacturing)));

        // ---- 4. Embalaje y flete (determinados por el producto)
        BigDecimal packaging = Money.nz(p.packagingCost());
        BigDecimal freight = Money.nz(p.freightCost());
        BigDecimal inCost = BigDecimal.ZERO, absorbed = BigDecimal.ZERO, sepPackaging = BigDecimal.ZERO, sepFreight = BigDecimal.ZERO;
        for (Charge ch : List.of(new Charge("Embalaje", packaging, p.packagingMode()), new Charge("Flete", freight, p.freightMode()))) {
            if (ch.amount.signum() == 0 || ch.mode == null) continue;
            switch (ch.mode) {
                case IN_COST -> {
                    inCost = inCost.add(ch.amount);
                    steps.add(new Step("COST", ch.label + " (incluido en el precio)", null, Money.money(ch.amount)));
                }
                case ABSORBED -> {
                    absorbed = absorbed.add(ch.amount);
                    steps.add(new Step("COST", ch.label + " (absorbido por Barbaro)", null, Money.money(ch.amount)));
                }
                case SEPARATE_CHARGE -> {
                    if (ch.label.equals("Embalaje")) sepPackaging = sepPackaging.add(ch.amount); else sepFreight = sepFreight.add(ch.amount);
                    steps.add(new Step("PRICE", ch.label + " (cargo independiente)", null, Money.money(ch.amount)));
                }
            }
        }

        // ---- 5. Costo total
        BigDecimal costForPrice = Money.internal(manufacturing.add(inCost));
        BigDecimal totalCost = Money.internal(costForPrice.add(absorbed));
        steps.add(new Step("COST", "Costo total", null, Money.money(totalCost)));

        // ---- 6. Precio de venta
        MarkupStrategy strategy = p.markupStrategy() != null ? p.markupStrategy() : in.globalMarkupStrategy();
        BigDecimal pct = p.markupStrategy() != null ? p.markupPercent() : in.globalMarkupPercent();
        BigDecimal unitPrice;
        if (strategy == null || pct == null) {
            errors.add(new Issue("MISSING_MARKUP", "Falta definir la estrategia de ganancia (incremento o margen) en Configuración comercial o en el producto.", null));
            unitPrice = Money.zero();
        } else if (strategy == MarkupStrategy.MARGIN_ON_SALE && pct.compareTo(Money.HUNDRED) >= 0) {
            errors.add(new Issue("INVALID_MARGIN", "El margen sobre venta debe ser menor a 100%.", null));
            unitPrice = Money.zero();
        } else {
            unitPrice = Money.money(applyMarkup(costForPrice, strategy, pct));
            String how = strategy == MarkupStrategy.MARKUP_ON_COST
                    ? "Incremento de " + pct.stripTrailingZeros().toPlainString() + "% sobre el costo"
                    : "Margen de " + pct.stripTrailingZeros().toPlainString() + "% sobre el precio de venta";
            steps.add(new Step("PRICE", "Precio unitario", how, unitPrice));
        }

        // ---- 7. Cantidad, descuento, IVA
        BigDecimal gross = Money.money(unitPrice.multiply(BigDecimal.valueOf(qty)));
        if (qty > 1) steps.add(new Step("PRICE", "Importe por " + qty + " piezas", null, gross));
        BigDecimal discount = discountAmount(gross, in.discountType(), in.discountValue(), errors);
        if (discount.signum() > 0) {
            String d = in.discountType() == DiscountType.PERCENT ? in.discountValue().stripTrailingZeros().toPlainString() + "%" : "monto fijo";
            steps.add(new Step("PRICE", "Descuento", d, discount.negate()));
        }
        BigDecimal net = gross.subtract(discount);
        steps.add(new Step("PRICE", "Subtotal", null, net));
        BigDecimal taxRate = in.applyTax() ? Money.nz(in.taxRate()) : BigDecimal.ZERO;
        BigDecimal tax = Money.money(net.multiply(taxRate).divide(Money.HUNDRED, 10, RoundingMode.HALF_UP));
        if (in.applyTax()) steps.add(new Step("PRICE", "IVA " + taxRate.stripTrailingZeros().toPlainString() + "%", null, tax));
        BigDecimal total = net.add(tax);
        steps.add(new Step("PRICE", "Total", null, total));

        BigDecimal lineCost = Money.money(totalCost.multiply(BigDecimal.valueOf(qty)));
        BigDecimal profit = net.subtract(lineCost);
        BigDecimal marginPct = net.signum() > 0 ? profit.multiply(Money.HUNDRED).divide(net, 2, RoundingMode.HALF_UP) : null;

        return new PricingResult(errors.isEmpty(), List.copyOf(errors), List.copyOf(warnings), List.copyOf(steps),
                List.copyOf(shownMaterials), Money.money(materialsCost), Money.money(manufacturing), Money.money(packaging),
                p.packagingMode(), Money.money(freight), p.freightMode(), Money.money(costForPrice), Money.money(totalCost),
                strategy, pct, unitPrice, qty, gross, discount, net, in.applyTax(), taxRate, tax, total,
                Money.money(sepFreight.multiply(BigDecimal.valueOf(qty))), Money.money(sepPackaging.multiply(BigDecimal.valueOf(qty))),
                profit, marginPct, custom);
    }

    // =================================================================== materiales

    /** Importe de cada material. linear/area: factores para materiales escalables (1 = medidas originales). */
    static List<MaterialResult> evaluate(List<MaterialLine> lines, BigDecimal linear, BigDecimal area, List<Issue> issues) {
        List<MaterialResult> out = new ArrayList<>();
        for (MaterialLine l : lines) out.add(evaluate(l, linear, area, issues));
        return out;
    }

    static MaterialResult evaluate(MaterialLine l, BigDecimal linear, BigDecimal area, List<Issue> issues) {
        Scaling scaling = l.scaling() == null ? Scaling.LINEAR : l.scaling();
        BigDecimal qty0 = Money.nz(l.quantity());
        BigDecimal qty = switch (scaling) {
            case LINEAR -> qty0.multiply(linear);
            case AREA -> qty0.multiply(area);
            case FIXED -> qty0;
        };
        qty = qty.setScale(Money.INTERNAL_SCALE, RoundingMode.HALF_UP);
        String label = "«" + l.name() + "»" + (l.typeName() == null ? "" : " (" + l.typeName() + ")");
        if (l.costBasis() == CostBasis.PER_PRODUCT) return perProduct(l, scaling, linear, area, issues, label);
        if (qty0.signum() <= 0) {
            issues.add(new Issue("INVALID_QUANTITY", "La cantidad del material " + label + " debe ser mayor a cero.", l.materialId()));
            return pending(l, qty0, qty, scaling);
        }
        if (!l.materialActive()) {
            issues.add(new Issue("MATERIAL_INACTIVE", "El material " + label + " está inactivo. Reactívalo o quítalo de la composición.", l.materialId()));
            return pending(l, qty0, qty, scaling);
        }
        if (l.materialUnitCode() != null && l.unitCode() != null && !l.materialUnitCode().equals(l.unitCode())) {
            issues.add(new Issue("UNIT_MISMATCH", "La cantidad del material " + label + " está en " + l.unitCode()
                    + " pero el material se cotiza por " + l.materialUnitCode() + ". Actualiza la cantidad.", l.materialId()));
            return pending(l, qty0, qty, scaling);
        }
        RuleData r = l.rule();
        BigDecimal price = l.materialUnitPrice();
        RuleType type = r == null ? RuleType.NO_CHANGE : r.ruleType();
        BigDecimal v = r == null ? BigDecimal.ZERO : Money.nz(r.value());
        String pctTxt = v.stripTrailingZeros().toPlainString() + "%";
        String missing = "Falta configurar el precio del material " + label + ".";
        switch (type) {
            case NO_CHANGE -> {
                if (price == null) return missing(l, qty0, qty, scaling, issues, missing);
                return result(l, qty0, qty, scaling, price, qty.multiply(price), r == null ? null : "Sin incremento");
            }
            case UNIT_PRICE -> {
                if (r.unitCode() != null && l.materialUnitCode() != null && !r.unitCode().equals(l.materialUnitCode())) {
                    issues.add(new Issue("UNIT_MISMATCH", "La regla «" + r.name() + "» está definida por " + r.unitCode()
                            + " pero el material " + label + " se cotiza por " + l.materialUnitCode() + ".", l.materialId()));
                    return pending(l, qty0, qty, scaling);
                }
                return result(l, qty0, qty, scaling, v, qty.multiply(v), "Precio autorizado por regla");
            }
            case PERCENTAGE -> {
                if (r.baseType() == BaseType.REFERENCE_PRICE) {
                    if (!Money.isPositive(r.referencePrice())) return missing(l, qty0, qty, scaling, issues,
                            "La regla «" + r.name() + "» no tiene precio de referencia.");
                    BigDecimal unit = r.referencePrice().add(Money.percentOf(r.referencePrice(), v));
                    return result(l, qty0, qty, scaling, unit, qty.multiply(unit),
                            "+" + pctTxt + " sobre referencia $" + Money.money(r.referencePrice()).toPlainString());
                }
                if (r.baseType() == BaseType.MATERIAL_UNIT_PRICE) {
                    if (price == null) return missing(l, qty0, qty, scaling, issues, missing);
                    BigDecimal unit = price.add(Money.percentOf(price, v));
                    return result(l, qty0, qty, scaling, unit, qty.multiply(unit), "+" + pctTxt + " sobre el precio del material");
                }
                issues.add(new Issue("RULE_UNSUPPORTED", "La regla «" + r.name() + "» usa una base de cálculo retirada. Edítala.", l.materialId()));
                return pending(l, qty0, qty, scaling);
            }
            case FIXED_AMOUNT -> {
                if (price == null) return missing(l, qty0, qty, scaling, issues, missing);
                return result(l, qty0, qty, scaling, price, qty.multiply(price).add(v), "+$" + Money.money(v).toPlainString() + " fijo");
            }
            case PER_UNIT -> {
                if (price == null) return missing(l, qty0, qty, scaling, issues, missing);
                BigDecimal unit = price.add(v);
                return result(l, qty0, qty, scaling, unit, qty.multiply(unit), "+$" + Money.money(v).toPlainString() + " por unidad");
            }
            default -> {
                issues.add(new Issue("RULE_UNSUPPORTED", "La regla «" + r.name() + "» es de un tipo retirado. Edítala.", l.materialId()));
                return pending(l, qty0, qty, scaling);
            }
        }
    }

    /**
     * Precio por mueble que da el carpintero: es el importe completo del material en este producto.
     * No se multiplica por cantidad ni se le aplican reglas por unidad. Con medidas especiales por componentes
     * se escala con el factor del material (lineal o de superficie); FIXED lo deja igual.
     */
    private static MaterialResult perProduct(MaterialLine l, Scaling scaling, BigDecimal linear, BigDecimal area, List<Issue> issues, String label) {
        BigDecimal one = BigDecimal.ONE;
        if (!l.materialActive()) {
            issues.add(new Issue("MATERIAL_INACTIVE", "El material " + label + " está inactivo. Reactívalo o quítalo de la composición.", l.materialId()));
            return new MaterialResult(l.materialId(), l.name(), l.typeName(), null, one, one, scaling, null, null, null, true, CostBasis.PER_PRODUCT);
        }
        if (l.productCost() == null || l.productCost().signum() < 0) {
            issues.add(new Issue("PRODUCT_COST_PENDING", "Falta el precio del carpintero para " + label + " en este mueble.", l.materialId()));
            return new MaterialResult(l.materialId(), l.name(), l.typeName(), null, one, one, scaling, null, null, null, true, CostBasis.PER_PRODUCT);
        }
        BigDecimal factor = switch (scaling) {
            case LINEAR -> linear;
            case AREA -> area;
            case FIXED -> one;
        };
        BigDecimal base = Money.internal(l.productCost());
        BigDecimal amount = Money.internal(base.multiply(factor));
        String desc = factor.compareTo(one) == 0 ? "Precio del carpintero por mueble"
                : "Precio del carpintero por mueble × " + factor.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
        return new MaterialResult(l.materialId(), l.name(), l.typeName(), null, one, factor.setScale(Money.INTERNAL_SCALE, RoundingMode.HALF_UP),
                scaling, base, amount, desc, false, CostBasis.PER_PRODUCT);
    }

    private static MaterialResult result(MaterialLine l, BigDecimal qty0, BigDecimal qty, Scaling s, BigDecimal unit, BigDecimal amount, String desc) {
        return new MaterialResult(l.materialId(), l.name(), l.typeName(), l.unitCode(), qty0, qty, s, Money.internal(unit),
                Money.internal(amount), desc, false, CostBasis.PER_UNIT);
    }

    private static MaterialResult pending(MaterialLine l, BigDecimal qty0, BigDecimal qty, Scaling s) {
        return new MaterialResult(l.materialId(), l.name(), l.typeName(), l.unitCode(), qty0, qty, s, null, null, null, true, CostBasis.PER_UNIT);
    }

    private static MaterialResult missing(MaterialLine l, BigDecimal qty0, BigDecimal qty, Scaling s, List<Issue> issues, String msg) {
        issues.add(new Issue("MATERIAL_PENDING", msg, l.materialId()));
        return pending(l, qty0, qty, s);
    }

    private static BigDecimal sum(List<MaterialResult> list) {
        BigDecimal t = BigDecimal.ZERO;
        for (MaterialResult m : list) if (!m.pending()) t = t.add(m.amount());
        return Money.internal(t);
    }

    // =================================================================== medidas personalizadas

    private record Adjusted(CustomResult result, List<MaterialResult> materials) {}

    private Adjusted adjust(CustomRequest req, ProductData p, CustomConfig cfg, List<MaterialLine> lines, BigDecimal referenceCost,
                            boolean supplierSource, List<Issue> errors, List<Issue> materialIssues) {
        if (!cfg.enabled() || cfg.referenceDimension() == null) {
            errors.add(new Issue("CUSTOM_DISABLED", "El producto " + p.code() + " no está habilitado para medidas personalizadas.", null));
            return null;
        }
        Dimension dim = cfg.referenceDimension();
        String unit = p.dimensionUnit() == null ? "cm" : p.dimensionUnit();
        Dims orig = p.dimensions() == null ? new Dims(null, null, null, null) : p.dimensions();
        BigDecimal original = orig.get(dim);
        if (original == null || original.signum() <= 0) {
            errors.add(new Issue("INVALID_ORIGINAL_MEASURE", "La medida original (" + dimensionName(dim) + ") de " + p.code()
                    + " debe ser mayor a cero para calcular medidas personalizadas.", null));
            return null;
        }
        String reqUnit = req.unit() == null || req.unit().isBlank() ? unit : req.unit();
        if (!TO_METERS.containsKey(reqUnit) || !TO_METERS.containsKey(unit)) {
            errors.add(new Issue("INVALID_UNIT", "Unidad de medida no válida: " + reqUnit + ".", null));
            return null;
        }
        Dims requested = new Dims(convert(req.length(), reqUnit, unit, orig.length()), convert(req.width(), reqUnit, unit, orig.width()),
                convert(req.height(), reqUnit, unit, orig.height()), convert(req.diameter(), reqUnit, unit, orig.diameter()));
        for (Dimension d : Dimension.values()) {
            BigDecimal raw = new Dims(req.length(), req.width(), req.height(), req.diameter()).get(d);
            if (raw != null && raw.signum() <= 0) {
                errors.add(new Issue("INVALID_MEASURE", "La medida solicitada (" + dimensionName(d) + ") debe ser mayor a cero.", null));
                return null;
            }
        }
        BigDecimal target = requested.get(dim);
        BigDecimal rawTarget = new Dims(req.length(), req.width(), req.height(), req.diameter()).get(dim);
        if (rawTarget == null || target == null || target.signum() <= 0) {
            errors.add(new Issue("INVALID_MEASURE", "Indica la medida solicitada (" + dimensionName(dim) + ").", null));
            return null;
        }
        if (cfg.minMeasure() != null && target.compareTo(cfg.minMeasure()) < 0
                || cfg.maxMeasure() != null && target.compareTo(cfg.maxMeasure()) > 0) {
            errors.add(new Issue("MEASURE_OUT_OF_RANGE", "La medida solicitada (" + plain(target) + " " + unit + ") está fuera del rango de fabricación configurado ("
                    + (cfg.minMeasure() == null ? "sin mínimo" : plain(cfg.minMeasure())) + " – "
                    + (cfg.maxMeasure() == null ? "sin máximo" : plain(cfg.maxMeasure())) + " " + unit + ").", null));
            return null;
        }
        BigDecimal factor = target.divide(original, FACTOR_SCALE, RoundingMode.HALF_UP);
        AdjustmentMethod method = cfg.method() == null ? AdjustmentMethod.PROPORTIONAL : cfg.method();
        BigDecimal adjusted;
        List<MaterialResult> mats = null;
        if (method == AdjustmentMethod.PROPORTIONAL) {
            // Regla de tres: costo × medida solicitada / medida original (sin redondear el factor antes)
            adjusted = Money.internal(referenceCost.multiply(target).divide(original, FACTOR_SCALE, RoundingMode.HALF_UP));
        } else {
            if (supplierSource) {
                errors.add(new Issue("METHOD_SOURCE_CONFLICT", "El ajuste por componentes requiere la composición de materiales como referencia, no el costo del proveedor.", null));
                return null;
            }
            BigDecimal area = BigDecimal.ONE;
            boolean needsArea = lines.stream().anyMatch(l -> l.scaling() == Scaling.AREA);
            if (needsArea) {
                BigDecimal ol = orig.length(), ow = orig.width();
                if (ol == null || ow == null || ol.signum() <= 0 || ow.signum() <= 0) {
                    errors.add(new Issue("AREA_NEEDS_DIMENSIONS", "Los materiales por superficie requieren largo y ancho originales del producto.", null));
                    return null;
                }
                area = requested.length().multiply(requested.width()).divide(ol.multiply(ow), FACTOR_SCALE, RoundingMode.HALF_UP);
            }
            mats = evaluate(lines, factor, area, materialIssues);
            adjusted = sum(mats);
        }
        BigDecimal difference = Money.internal(adjusted.subtract(referenceCost));
        return new Adjusted(new CustomResult(dim, unit, original, target.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros(), factor, method,
                supplierSource ? ReferenceSource.SUPPLIER : ReferenceSource.MATERIALS, referenceCost, adjusted, difference, orig, requested), mats);
    }

    /** Convierte una medida entre unidades (mm, cm, m, in). Si no se indicó, conserva la original. */
    public static BigDecimal convert(BigDecimal value, String from, String to, BigDecimal fallback) {
        if (value == null) return fallback;
        if (from.equals(to)) return value;
        return value.multiply(TO_METERS.get(from)).divide(TO_METERS.get(to), 6, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    public static boolean validUnit(String unit) {
        return unit != null && TO_METERS.containsKey(unit);
    }

    // =================================================================== utilidades

    private record Charge(String label, BigDecimal amount, ChargeMode mode) {}

    static BigDecimal applyMarkup(BigDecimal cost, MarkupStrategy strategy, BigDecimal pct) {
        BigDecimal rate = pct.divide(Money.HUNDRED, 10, RoundingMode.HALF_UP);
        return strategy == MarkupStrategy.MARKUP_ON_COST
                ? cost.multiply(BigDecimal.ONE.add(rate))
                : cost.divide(BigDecimal.ONE.subtract(rate), 10, RoundingMode.HALF_UP);
    }

    static BigDecimal discountAmount(BigDecimal gross, DiscountType type, BigDecimal value, List<Issue> errors) {
        if (type == null || value == null || value.signum() == 0) return Money.zero();
        if (value.signum() < 0) {
            errors.add(new Issue("INVALID_DISCOUNT", "El descuento no puede ser negativo.", null));
            return Money.zero();
        }
        BigDecimal d;
        if (type == DiscountType.PERCENT) {
            if (value.compareTo(Money.HUNDRED) > 0) {
                errors.add(new Issue("INVALID_DISCOUNT", "El descuento no puede ser mayor a 100%.", null));
                return Money.zero();
            }
            d = Money.money(gross.multiply(value).divide(Money.HUNDRED, 10, RoundingMode.HALF_UP));
        } else {
            d = Money.money(value);
        }
        if (d.compareTo(gross) > 0) {
            errors.add(new Issue("INVALID_DISCOUNT", "El descuento no puede ser mayor al importe.", null));
            return Money.zero();
        }
        return d;
    }

    public static String dimensionName(Dimension d) {
        if (d == null) return "";
        return switch (d) {
            case LENGTH -> "largo";
            case WIDTH -> "ancho";
            case HEIGHT -> "alto";
            case DIAMETER -> "diámetro";
        };
    }

    private static String qtyText(BigDecimal q) {
        return q == null ? "0" : q.stripTrailingZeros().toPlainString();
    }

    private static String plain(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }
}
