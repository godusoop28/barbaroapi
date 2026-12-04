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
 *   <li>Mano de obra fija del producto (carpintería, tapicería, otros). No cambia al personalizar.</li>
 *   <li>Materiales fijos de la composición: cantidad × precio autorizado, con la regla del material.</li>
 *   <li>Opciones personalizables: el material elegido de cada opción (consumo × precio vigente, o importe
 *       particular del material en este mueble). La selección sustituye a la predeterminada: nunca se suman dos.</li>
 *   <li>Costo de referencia = mano de obra + materiales fijos + opciones, o el costo confirmado por el proveedor
 *       (que sustituye mano de obra y materiales fijos) + opciones.</li>
 *   <li>Medidas personalizadas (opcional): A · proporcional (regla de tres) o B · por componentes
 *       (la mano de obra fija no se escala).</li>
 *   <li>Emplaye y flete según su modalidad (incluido, cargo independiente o absorbido; nunca dos a la vez).</li>
 *   <li>Precio de venta según la modalidad del producto: calculado (estrategia de ganancia), precio base
 *       + ajustes por personalización (la diferencia de costo lleva la misma estrategia) o precio fijo.</li>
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
        List<LaborLine> laborLines = in.labor() == null ? List.of() : in.labor();
        List<OptionChoice> optionLines = in.options() == null ? List.of() : in.options();
        PricingMode mode = p.pricingMode() == null ? PricingMode.COST_PLUS : p.pricingMode();

        // ---- 1. Mano de obra fija
        // Con costo de proveedor como referencia, mano de obra y materiales fijos son informativos.
        List<Issue> fabricationIssues = supplierSource ? warnings : errors;
        List<LaborResult> labor = new ArrayList<>();
        BigDecimal laborCost = BigDecimal.ZERO;
        for (LaborLine l : laborLines) {
            boolean pending = l.amount() == null || l.amount().signum() < 0;
            if (pending) {
                fabricationIssues.add(new Issue("LABOR_PENDING", "Falta el importe de «" + l.label() + "» de " + p.code() + ". Captúralo en la ficha del producto.", null));
            } else {
                laborCost = laborCost.add(l.amount());
            }
            labor.add(new LaborResult(l.concept(), l.label(), pending ? null : Money.internal(l.amount()), l.supplierId(), l.supplierName(), pending));
        }
        laborCost = Money.internal(laborCost);

        // ---- 2. Materiales fijos a las medidas originales
        List<MaterialResult> baseMaterials = evaluate(lines, BigDecimal.ONE, BigDecimal.ONE, fabricationIssues);
        BigDecimal materialsCost = sum(baseMaterials);

        // ---- 3. Opciones personalizables (siempre cuentan, también con costo de proveedor)
        List<OptionResult> baseOptions = evaluateOptions(optionLines, BigDecimal.ONE, BigDecimal.ONE, errors);
        BigDecimal optionsCost = sumOptions(baseOptions);

        // ---- 4. Costo de referencia
        BigDecimal referenceCost;
        if (supplierSource) {
            if (!Money.isPositive(cfg.supplierReferenceCost())) {
                errors.add(new Issue("MISSING_SUPPLIER_COST", "Falta el costo confirmado por el proveedor para la medida original de " + p.code() + ".", null));
                referenceCost = optionsCost;
            } else {
                referenceCost = Money.internal(cfg.supplierReferenceCost().add(optionsCost));
            }
        } else {
            if (lines.isEmpty() && laborLines.isEmpty() && optionLines.isEmpty() && mode == PricingMode.COST_PLUS) {
                errors.add(new Issue("NO_COMPOSITION", "El producto " + p.code() + " no tiene mano de obra, materiales ni opciones configurados. Complétalos en su ficha para calcular el costo.", null));
            }
            referenceCost = Money.internal(laborCost.add(materialsCost).add(optionsCost));
        }

        // ---- 5. Medidas personalizadas
        CustomResult custom = null;
        List<MaterialResult> shownMaterials = baseMaterials;
        List<OptionResult> shownOptions = baseOptions;
        BigDecimal manufacturing = referenceCost;
        if (in.custom() != null) {
            Adjusted adj = adjust(in.custom(), p, cfg, lines, optionLines, laborCost, referenceCost, supplierSource, errors, fabricationIssues);
            if (adj != null) {
                custom = adj.result;
                manufacturing = adj.result.adjustedCost();
                if (adj.materials != null) shownMaterials = adj.materials;
                if (adj.options != null) shownOptions = adj.options;
            }
        }

        if (!supplierSource) {
            for (LaborResult l : labor) {
                if (!l.pending()) steps.add(new Step("COST", l.label() + " (mano de obra fija)", l.supplierName() == null ? null : "Proveedor: " + l.supplierName(), Money.money(l.amount())));
            }
        }
        if (!supplierSource || custom == null || custom.method() == AdjustmentMethod.BY_COMPONENTS) {
            if (!supplierSource) {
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
            for (OptionResult o : shownOptions) {
                if (o.pending() || o.materialId() == null) continue;
                String detail = o.pricing() == OptionPricing.PER_PRODUCT ? "Importe para este mueble"
                        : qtyText(o.quantity()) + " " + o.unitCode() + " × $" + Money.money(o.unitPrice()).toPlainString()
                        + (o.ruleDescription() == null ? "" : " · " + o.ruleDescription());
                steps.add(new Step("COST", o.label() + ": " + o.materialName(), detail, Money.money(o.amount())));
            }
        }
        if (supplierSource) {
            steps.add(new Step("COST", "Costo confirmado por el proveedor (medida original)", null, Money.money(Money.nz(cfg.supplierReferenceCost()))));
            if (custom != null && custom.method() == AdjustmentMethod.PROPORTIONAL) {
                for (OptionResult o : shownOptions) {
                    if (o.pending() || o.materialId() == null) continue;
                    steps.add(new Step("COST", o.label() + ": " + o.materialName(), null, Money.money(o.amount())));
                }
            }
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

        // ---- 6. Emplaye y flete (modalidad del producto; importe ajustable por partida si el producto lo permite)
        BigDecimal packaging = in.packagingOverride() != null ? in.packagingOverride() : Money.nz(p.packagingCost());
        BigDecimal freight = in.freightOverride() != null ? in.freightOverride() : Money.nz(p.freightCost());
        if (packaging.signum() < 0 || freight.signum() < 0) {
            errors.add(new Issue("INVALID_CHARGE", "El flete y el emplaye no pueden ser negativos.", null));
            packaging = packaging.max(BigDecimal.ZERO);
            freight = freight.max(BigDecimal.ZERO);
        }
        BigDecimal inCost = BigDecimal.ZERO, absorbed = BigDecimal.ZERO, sepPackaging = BigDecimal.ZERO, sepFreight = BigDecimal.ZERO;
        for (Charge ch : List.of(new Charge("Emplaye", packaging, p.packagingMode()), new Charge("Flete", freight, p.freightMode()))) {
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
                    if (ch.label.equals("Emplaye")) sepPackaging = sepPackaging.add(ch.amount); else sepFreight = sepFreight.add(ch.amount);
                    steps.add(new Step("PRICE", ch.label + " (cargo independiente)", null, Money.money(ch.amount)));
                }
            }
        }

        // ---- 7. Costo total
        BigDecimal costForPrice = Money.internal(manufacturing.add(inCost));
        BigDecimal totalCost = Money.internal(costForPrice.add(absorbed));
        steps.add(new Step("COST", "Costo total", null, Money.money(totalCost)));

        // ---- 8. Precio de venta según la modalidad
        MarkupStrategy strategy = p.markupStrategy() != null ? p.markupStrategy() : in.globalMarkupStrategy();
        BigDecimal pct = p.markupStrategy() != null ? p.markupPercent() : in.globalMarkupPercent();
        BigDecimal unitPrice = Money.zero();
        BigDecimal adjustment = null;
        switch (mode) {
            case COST_PLUS -> {
                if (markupError(strategy, pct, errors)) break;
                unitPrice = Money.money(applyMarkup(costForPrice, strategy, pct));
                steps.add(new Step("PRICE", "Precio unitario", markupText(strategy, pct), unitPrice));
            }
            case FIXED_PRICE -> {
                if (!Money.isPositive(p.basePrice())) {
                    errors.add(new Issue("BASE_PRICE_PENDING", "Falta el precio fijo de " + p.code() + ". Captúralo en la ficha del producto.", null));
                    break;
                }
                unitPrice = Money.money(p.basePrice());
                steps.add(new Step("PRICE", "Precio unitario", "Precio fijo del producto (la personalización no lo modifica)", unitPrice));
            }
            case BASE_PLUS_OPTIONS -> {
                if (!Money.isPositive(p.basePrice())) {
                    errors.add(new Issue("BASE_PRICE_PENDING", "Falta el precio base de " + p.code() + ". Captúralo en la ficha del producto.", null));
                    break;
                }
                BigDecimal base = Money.money(p.basePrice());
                steps.add(new Step("PRICE", "Precio base", "Configuración predeterminada", base));
                PricingResult def = calculate(new PricingInput(new ProductData(p.id(), p.code(), p.markupStrategy(), p.markupPercent(),
                        p.packagingCost(), p.packagingMode(), p.freightCost(), p.freightMode(), p.dimensionUnit(), p.dimensions(), p.custom(),
                        PricingMode.COST_PLUS, null), lines, null, in.globalMarkupStrategy(), in.globalMarkupPercent(), false, in.taxRate(), 1,
                        null, null, laborLines, in.defaultOptions() == null ? optionLines : in.defaultOptions(), null, null, null));
                boolean defaultReady = def.errors().stream().allMatch(e -> "MISSING_MARKUP".equals(e.code()) || "INVALID_MARGIN".equals(e.code()));
                if (!defaultReady) {
                    errors.add(new Issue("DEFAULT_CONFIG_PENDING", "La configuración predeterminada de " + p.code()
                            + " tiene importes pendientes; no es posible calcular el ajuste por personalización.", null));
                    break;
                }
                BigDecimal delta = Money.internal(costForPrice.subtract(def.costForPrice()));
                if (delta.signum() == 0) {
                    adjustment = Money.zero();
                    unitPrice = base;
                } else {
                    if (markupError(strategy, pct, errors)) break;
                    adjustment = Money.money(applyMarkup(delta, strategy, pct));
                    unitPrice = base.add(adjustment);
                    steps.add(new Step("PRICE", "Ajuste por personalización", markupText(strategy, pct) + " sobre la diferencia de costo", adjustment));
                }
                if (unitPrice.signum() <= 0) {
                    errors.add(new Issue("INVALID_PRICE", "El precio resultante de " + p.code() + " no es válido. Revisa el precio base y las opciones.", null));
                    unitPrice = Money.zero();
                    break;
                }
                steps.add(new Step("PRICE", "Precio unitario", null, unitPrice));
            }
        }

        // ---- 9. Cantidad, descuento, IVA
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
                profit, marginPct, custom, List.copyOf(labor), Money.money(laborCost), List.copyOf(shownOptions), Money.money(optionsCost),
                mode, p.basePrice() == null ? null : Money.money(p.basePrice()), adjustment);
    }

    private static boolean markupError(MarkupStrategy strategy, BigDecimal pct, List<Issue> errors) {
        if (strategy == null || pct == null) {
            errors.add(new Issue("MISSING_MARKUP", "Falta definir la estrategia de ganancia (incremento o margen) en Configuración comercial o en el producto.", null));
            return true;
        }
        if (strategy == MarkupStrategy.MARGIN_ON_SALE && pct.compareTo(Money.HUNDRED) >= 0) {
            errors.add(new Issue("INVALID_MARGIN", "El margen sobre venta debe ser menor a 100%.", null));
            return true;
        }
        return false;
    }

    private static String markupText(MarkupStrategy strategy, BigDecimal pct) {
        return strategy == MarkupStrategy.MARKUP_ON_COST
                ? "Incremento de " + pct.stripTrailingZeros().toPlainString() + "% sobre el costo"
                : "Margen de " + pct.stripTrailingZeros().toPlainString() + "% sobre el precio de venta";
    }

    // =================================================================== opciones personalizables

    /** Importe del material elegido en cada opción. linear/area: factores de escalado (1 = medidas originales). */
    static List<OptionResult> evaluateOptions(List<OptionChoice> options, BigDecimal linear, BigDecimal area, List<Issue> issues) {
        List<OptionResult> out = new ArrayList<>();
        for (OptionChoice o : options) {
            MaterialLine l = o.line();
            if (l == null) {
                if (o.required()) issues.add(new Issue("OPTION_NOT_SELECTED", "Selecciona " + o.label().toLowerCase(Locale.ROOT) + " para cotizar.", null));
                out.add(new OptionResult(o.optionId(), o.kind(), o.label(), o.pricing(), null, null, null, null, null, null, null, null, o.required()));
                continue;
            }
            List<Issue> local = new ArrayList<>();
            MaterialResult m = evaluate(l, linear, area, local);
            for (Issue i : local) {
                String msg = "PRODUCT_COST_PENDING".equals(i.code())
                        ? "Falta el importe de «" + l.name() + "» para " + o.label().toLowerCase(Locale.ROOT) + " en este mueble. Configúralo en la ficha del producto."
                        : i.message();
                issues.add(new Issue(i.code(), msg, i.materialId()));
            }
            out.add(new OptionResult(o.optionId(), o.kind(), o.label(), o.pricing(), l.materialId(), l.name(), l.typeName(),
                    m.costBasis() == CostBasis.PER_PRODUCT ? null : m.quantity(), m.costBasis() == CostBasis.PER_PRODUCT ? null : l.unitCode(),
                    m.unitPrice(), m.amount(), m.ruleDescription(), m.pending()));
        }
        return out;
    }

    private static BigDecimal sumOptions(List<OptionResult> list) {
        BigDecimal t = BigDecimal.ZERO;
        for (OptionResult o : list) if (!o.pending() && o.amount() != null) t = t.add(o.amount());
        return Money.internal(t);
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

    private record Adjusted(CustomResult result, List<MaterialResult> materials, List<OptionResult> options) {}

    private Adjusted adjust(CustomRequest req, ProductData p, CustomConfig cfg, List<MaterialLine> lines, List<OptionChoice> optionLines,
                            BigDecimal laborCost, BigDecimal referenceCost, boolean supplierSource, List<Issue> errors, List<Issue> materialIssues) {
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
        List<OptionResult> opts = null;
        if (method == AdjustmentMethod.PROPORTIONAL) {
            // Regla de tres: costo × medida solicitada / medida original (sin redondear el factor antes)
            adjusted = Money.internal(referenceCost.multiply(target).divide(original, FACTOR_SCALE, RoundingMode.HALF_UP));
        } else {
            if (supplierSource) {
                errors.add(new Issue("METHOD_SOURCE_CONFLICT", "El ajuste por componentes requiere la composición de materiales como referencia, no el costo del proveedor.", null));
                return null;
            }
            BigDecimal area = BigDecimal.ONE;
            boolean needsArea = lines.stream().anyMatch(l -> l.scaling() == Scaling.AREA)
                    || optionLines.stream().anyMatch(o -> o.line() != null && o.line().scaling() == Scaling.AREA);
            if (needsArea) {
                BigDecimal ol = orig.length(), ow = orig.width();
                if (ol == null || ow == null || ol.signum() <= 0 || ow.signum() <= 0) {
                    errors.add(new Issue("AREA_NEEDS_DIMENSIONS", "Los materiales por superficie requieren largo y ancho originales del producto.", null));
                    return null;
                }
                area = requested.length().multiply(requested.width()).divide(ol.multiply(ow), FACTOR_SCALE, RoundingMode.HALF_UP);
            }
            mats = evaluate(lines, factor, area, new ArrayList<>());
            opts = evaluateOptions(optionLines, factor, area, new ArrayList<>());
            // La mano de obra fija no se escala con la medida.
            adjusted = Money.internal(laborCost.add(sum(mats)).add(sumOptions(opts)));
        }
        BigDecimal difference = Money.internal(adjusted.subtract(referenceCost));
        return new Adjusted(new CustomResult(dim, unit, original, target.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros(), factor, method,
                supplierSource ? ReferenceSource.SUPPLIER : ReferenceSource.MATERIALS, referenceCost, adjusted, difference, orig, requested), mats, opts);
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
