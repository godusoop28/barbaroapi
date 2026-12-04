package com.barbaro.api.pricing;

import com.barbaro.api.common.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

import static com.barbaro.api.pricing.PricingModel.*;

/**
 * Motor de costos y precios. Función pura: no consulta base de datos ni ejecuta fórmulas arbitrarias.
 * Es la única fuente de verdad de los cálculos económicos (docs/MOTOR_PRECIOS.md).
 *
 * <h3>Dos decisiones independientes</h3>
 * <ul>
 *   <li><b>Costo de fabricación</b> ({@link CostMethod}):
 *     AUTOMATIC = materiales (cantidad × precio, o importe manual del material);
 *     MANUAL = presupuestos y costos de fabricación capturados (más materiales con importe manual);
 *     MIXED = presupuestos + materiales automáticos. Los materiales INCLUDED/INFORMATIVE nunca se suman.</li>
 *   <li><b>Precio de venta</b> ({@link PriceMethod}): AUTOMATIC = costo × estrategia (incremento o margen);
 *     MANUAL = precio establecido por la administradora, que no cambia al cambiar costos.</li>
 * </ul>
 *
 * <h3>Secuencia</h3>
 * <ol>
 *   <li>Materiales: importe de los económicos; los incluidos en un presupuesto o informativos sólo se describen.</li>
 *   <li>Presupuestos: importe × cantidad de cada concepto (pendiente ≠ cero).</li>
 *   <li>Medidas personalizadas (opcional): A · proporcional (regla de tres sobre el costo) o B · por componentes
 *       (cada material/concepto según su escalamiento: lineal, superficie, fijo o manual). El factor no se vuelve
 *       a aplicar al total.</li>
 *   <li>Costo de fabricación; flete, embalaje y flete+embalaje combinado según su modalidad; costo total.</li>
 *   <li>Precio sugerido (estrategia) y precio de venta (sugerido, manual, ajustado por medidas o especial).</li>
 *   <li>Cantidad, descuento, IVA e importe final; ganancia estimada sólo si se conocen todos los costos.</li>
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
        /* Faltantes de costo: bloquean sólo cuando el precio depende del costo. */
        List<Issue> costIssues = new ArrayList<>();
        List<Step> steps = new ArrayList<>();
        ProductData p = in.product();
        int qty = Math.max(in.quantity(), 1);
        CostMethod method = p.costMethod() == null ? CostMethod.AUTOMATIC : p.costMethod();
        PriceMethod priceMethod = p.priceMethod() == null ? PriceMethod.AUTOMATIC : p.priceMethod();
        CustomConfig cfg = p.custom() == null
                ? new CustomConfig(false, null, AdjustmentMethod.PROPORTIONAL, ReferenceSource.MATERIALS, null, null, null)
                : p.custom();
        // El costo confirmado por proveedor (medidas especiales) es la referencia histórica de la modalidad automática.
        boolean supplierSource = method == CostMethod.AUTOMATIC && cfg.enabled() && cfg.source() == ReferenceSource.SUPPLIER;
        List<MaterialLine> lines = in.materials() == null ? List.of() : in.materials();
        List<CostItemLine> items = in.costItems() == null ? List.of() : in.costItems();
        boolean useItems = method != CostMethod.AUTOMATIC;

        // ---- 1. Materiales a las medidas originales
        // Con costo de proveedor como referencia, los materiales son informativos: sus faltantes no bloquean.
        List<MaterialResult> baseMaterials = evaluateLines(lines, BigDecimal.ONE, BigDecimal.ONE, method, supplierSource,
                supplierSource ? warnings : costIssues, warnings);
        BigDecimal materialsCost = sumCounted(baseMaterials);

        // ---- 2. Presupuestos y costos de fabricación
        List<CostItemResult> baseItems = useItems ? evaluateItems(items, BigDecimal.ONE, BigDecimal.ONE, false, costIssues) : List.of();
        if (!useItems && !items.isEmpty()) {
            warnings.add(new Issue("COST_ITEMS_IGNORED", "El producto calcula su costo sólo con materiales: los presupuestos registrados no se suman. "
                    + "Cambia el método de fabricación a Manual o Mixto para usarlos.", null));
        }
        BigDecimal itemsCost = sumItems(baseItems);

        // ---- 3. Costo de referencia
        BigDecimal referenceCost;
        if (supplierSource) {
            if (!Money.isPositive(cfg.supplierReferenceCost())) {
                costIssues.add(new Issue("MISSING_SUPPLIER_COST", "Falta el costo confirmado por el proveedor para la medida original de " + p.code() + ".", null));
                referenceCost = BigDecimal.ZERO;
            } else {
                referenceCost = Money.internal(cfg.supplierReferenceCost());
            }
        } else {
            boolean anyEconomic = baseMaterials.stream().anyMatch(MaterialResult::counted) || !baseItems.isEmpty();
            if (!anyEconomic) {
                costIssues.add(method == CostMethod.AUTOMATIC
                        ? new Issue("NO_COMPOSITION", "El producto " + p.code() + " no tiene materiales configurados. Selecciónalos en su ficha para calcular el costo.", null)
                        : new Issue("NO_COST_ITEMS", "El producto " + p.code() + " no tiene presupuestos ni costos de fabricación capturados.", null));
            }
            referenceCost = Money.internal(materialsCost.add(itemsCost));
        }

        // ---- 4. Medidas personalizadas
        CustomResult custom = null;
        List<MaterialResult> shownMaterials = baseMaterials;
        List<CostItemResult> shownItems = baseItems;
        BigDecimal manufacturing = referenceCost;
        if (in.custom() != null) {
            Adjusted adj = adjust(in.custom(), p, cfg, method, lines, useItems ? items : List.of(), baseItems, referenceCost, supplierSource,
                    errors, costIssues, warnings);
            if (adj != null) {
                custom = adj.result;
                manufacturing = adj.result.adjustedCost();
                if (adj.materials != null) shownMaterials = adj.materials;
                if (adj.items != null) shownItems = adj.items;
            }
        }

        boolean componentDetail = custom == null || custom.method() == AdjustmentMethod.BY_COMPONENTS;
        if (componentDetail) {
            for (CostItemResult it : shownItems) {
                if (it.pending()) continue;
                String label = it.concept() + (it.supplierName() == null || it.concept().equalsIgnoreCase(it.supplierName()) ? "" : " · " + it.supplierName());
                String detail = it.overridden() ? "Importe ajustado en la cotización"
                        : it.estimated() ? "Estimado: $" + Money.money(it.originalAmount()).toPlainString() + " × "
                            + it.factor().setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + " (no confirmado por el proveedor)"
                        : it.quantity().compareTo(BigDecimal.ONE) != 0 ? qtyText(it.quantity()) + " × $" + Money.money(it.unitAmount()).toPlainString()
                        : null;
                steps.add(new Step("COST", label, detail, Money.money(it.amount())));
            }
        }
        if (!supplierSource && componentDetail) {
            for (MaterialResult m : shownMaterials) {
                if (!m.counted()) {
                    if (m.costMode() == MaterialCostMode.INCLUDED) steps.add(new Step("COST", m.name(), m.ruleDescription(), null));
                    continue;
                }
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

        // ---- 5. Embalaje, flete y flete+embalaje combinado (determinados por el producto)
        BigDecimal packaging = Money.nz(p.packagingCost());
        BigDecimal freight = Money.nz(p.freightCost());
        BigDecimal logistics = Money.nz(p.logisticsCost());
        BigDecimal inCost = BigDecimal.ZERO, absorbed = BigDecimal.ZERO, sepPackaging = BigDecimal.ZERO, sepFreight = BigDecimal.ZERO;
        for (Charge ch : List.of(new Charge("Embalaje", packaging, p.packagingMode()), new Charge("Flete", freight, p.freightMode()),
                new Charge("Flete y embalaje", logistics, p.logisticsMode()))) {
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

        // ---- 6. Costo total
        BigDecimal costForPrice = Money.internal(manufacturing.add(inCost));
        BigDecimal totalCost = Money.internal(costForPrice.add(absorbed));
        boolean costKnown = costIssues.isEmpty();
        steps.add(new Step("COST", costKnown ? "Costo total" : "Costo total (incompleto: hay costos pendientes)", null, Money.money(totalCost)));

        // ---- 7. Precio sugerido y precio de venta
        MarkupStrategy strategy = p.markupStrategy() != null ? p.markupStrategy() : in.globalMarkupStrategy();
        BigDecimal pct = p.markupStrategy() != null ? p.markupPercent() : in.globalMarkupPercent();
        Issue strategyIssue = strategy == null || pct == null
                ? new Issue("MISSING_MARKUP", "Falta definir la estrategia de ganancia (incremento o margen) en Configuración comercial o en el producto.", null)
                : strategy == MarkupStrategy.MARGIN_ON_SALE && pct.compareTo(Money.HUNDRED) >= 0
                ? new Issue("INVALID_MARGIN", "El margen sobre venta debe ser menor a 100%.", null) : null;
        String how = strategyIssue != null ? null : strategy == MarkupStrategy.MARKUP_ON_COST
                ? "Incremento de " + pct.stripTrailingZeros().toPlainString() + "% sobre el costo"
                : "Margen de " + pct.stripTrailingZeros().toPlainString() + "% sobre el precio de venta";
        BigDecimal suggested = costKnown && strategyIssue == null ? Money.money(applyMarkup(costForPrice, strategy, pct)) : null;
        BigDecimal manualPrice = Money.isPositive(p.manualPrice()) ? Money.money(p.manualPrice()) : null;

        PriceSource source = null;
        BigDecimal unitPrice = null;
        boolean priceNeedsCost = false;
        String priceDetail = null;
        if (in.customPriceMode() == CustomPriceMode.SPECIAL || in.specialUnitPrice() != null) {
            if (!Money.isPositive(in.specialUnitPrice())) {
                errors.add(new Issue("SPECIAL_PRICE_REQUIRED", "Indica el precio especial de la partida (sin IVA).", null));
            } else {
                unitPrice = Money.money(in.specialUnitPrice());
                source = PriceSource.SPECIAL;
                priceDetail = "Precio especial autorizado para esta partida";
            }
        } else if (priceMethod == PriceMethod.AUTOMATIC) {
            priceNeedsCost = true;
            if (strategyIssue != null) errors.add(strategyIssue);
            unitPrice = suggested;
            source = custom == null ? PriceSource.SUGGESTED : PriceSource.CUSTOM_RECALCULATED;
            priceDetail = how;
        } else if (manualPrice == null) {
            errors.add(new Issue("MISSING_MANUAL_PRICE", "Falta el precio de venta manual de " + p.code() + ".", null));
        } else if (custom == null) {
            unitPrice = manualPrice;
            source = PriceSource.MANUAL;
            priceDetail = "Precio de venta establecido manualmente";
        } else {
            CustomPriceMode mode = in.customPriceMode() != null ? in.customPriceMode()
                    : costKnown && strategyIssue == null ? CustomPriceMode.RECALCULATE : CustomPriceMode.PROPORTIONAL;
            if (mode == CustomPriceMode.RECALCULATE) {
                priceNeedsCost = true;
                if (strategyIssue != null) errors.add(strategyIssue);
                unitPrice = suggested;
                source = PriceSource.CUSTOM_RECALCULATED;
                priceDetail = how == null ? null : how + " (costo estimado por medidas)";
            } else {
                unitPrice = Money.money(manualPrice.multiply(custom.factor()));
                source = PriceSource.CUSTOM_PROPORTIONAL;
                priceDetail = "Precio manual $" + manualPrice.toPlainString() + " × "
                        + custom.factor().setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + " (proporcional a la medida)";
            }
        }
        if (priceNeedsCost) {
            errors.addAll(costIssues);
        } else if (!costKnown) {
            warnings.addAll(costIssues);
            warnings.add(new Issue("COST_PENDING", "El costo de fabricación está pendiente: la ganancia no está disponible y la rentabilidad no está confirmada.", null));
        }
        if (suggested != null && source != PriceSource.SUGGESTED && source != PriceSource.CUSTOM_RECALCULATED) {
            steps.add(new Step("COST", "Precio sugerido", how, suggested));
        }
        if (unitPrice == null) {
            unitPrice = Money.zero();
        } else {
            steps.add(new Step("PRICE", "Precio unitario", priceDetail, unitPrice));
        }
        if (source == PriceSource.MANUAL && suggested != null && unitPrice.compareTo(suggested) < 0) {
            warnings.add(new Issue("BELOW_SUGGESTED", "El precio manual ($" + unitPrice.toPlainString() + ") está $"
                    + suggested.subtract(unitPrice).toPlainString() + " por debajo del precio sugerido ($" + suggested.toPlainString() + ").", null));
        }

        // ---- 8. Cantidad, descuento, IVA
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

        // ---- 9. Ganancia estimada (bruta comercial): sólo con todos los costos conocidos
        BigDecimal profit = null, marginPct = null, markupPct = null;
        if (costKnown && source != null) {
            BigDecimal lineCost = Money.money(totalCost.multiply(BigDecimal.valueOf(qty)));
            profit = net.subtract(lineCost);
            marginPct = net.signum() > 0 ? profit.multiply(Money.HUNDRED).divide(net, 2, RoundingMode.HALF_UP) : null;
            markupPct = lineCost.signum() > 0 ? profit.multiply(Money.HUNDRED).divide(lineCost, 2, RoundingMode.HALF_UP) : null;
            if (profit.signum() < 0) {
                warnings.add(new Issue("NEGATIVE_PROFIT", "El precio de venta es menor que el costo total: la ganancia estimada es negativa ($"
                        + profit.toPlainString() + ").", null));
            }
        }

        return new PricingResult(errors.isEmpty(), List.copyOf(errors), List.copyOf(warnings), List.copyOf(steps),
                List.copyOf(shownMaterials), Money.money(materialsCost), Money.money(manufacturing), Money.money(packaging),
                p.packagingMode(), Money.money(freight), p.freightMode(), Money.money(costForPrice), Money.money(totalCost),
                strategy, pct, unitPrice, qty, gross, discount, net, in.applyTax(), taxRate, tax, total,
                Money.money(sepFreight.multiply(BigDecimal.valueOf(qty))), Money.money(sepPackaging.multiply(BigDecimal.valueOf(qty))),
                profit, marginPct, custom, method, priceMethod, source, costKnown, List.copyOf(shownItems), Money.money(itemsCost),
                Money.money(logistics), p.logisticsMode(), suggested, manualPrice, markupPct);
    }

    // =================================================================== presupuestos

    /**
     * Importe de cada concepto: importe × cantidad × factor de su escalamiento. Un concepto con escalamiento MANUAL
     * requiere capturar su nuevo importe cuando cambian las medidas. Un importe capturado en la partida sustituye
     * al del producto y no se vuelve a escalar.
     */
    static List<CostItemResult> evaluateItems(List<CostItemLine> items, BigDecimal linear, BigDecimal area, boolean customMeasures, List<Issue> issues) {
        List<CostItemResult> out = new ArrayList<>();
        for (CostItemLine it : items) {
            BigDecimal q = it.quantity() == null || it.quantity().signum() <= 0 ? BigDecimal.ONE : it.quantity();
            ItemScaling scaling = it.scaling() == null ? ItemScaling.LINEAR : it.scaling();
            BigDecimal original = it.amount() == null ? null : Money.internal(it.amount().multiply(q));
            if (it.overrideAmount() != null) {
                out.add(new CostItemResult(it.id(), it.concept(), it.type(), it.supplierId(), it.supplierName(), it.amount(), q, original,
                        Money.internal(it.overrideAmount()), scaling, BigDecimal.ONE, false, true, false));
                continue;
            }
            if (it.amount() == null) {
                issues.add(new Issue("COST_ITEM_PENDING", "Falta el importe de «" + it.concept() + "».", null));
                out.add(new CostItemResult(it.id(), it.concept(), it.type(), it.supplierId(), it.supplierName(), null, q, null, null,
                        scaling, BigDecimal.ONE, false, false, true));
                continue;
            }
            BigDecimal factor = switch (scaling) {
                case LINEAR -> linear;
                case AREA -> area;
                case FIXED -> BigDecimal.ONE;
                case MANUAL -> BigDecimal.ONE;
            };
            if (scaling == ItemScaling.MANUAL && customMeasures) {
                issues.add(new Issue("MANUAL_ITEM_NEEDS_AMOUNT", "«" + it.concept() + "» se ajusta manualmente: indica su nuevo importe para la medida solicitada.", null));
                out.add(new CostItemResult(it.id(), it.concept(), it.type(), it.supplierId(), it.supplierName(), it.amount(), q, original, null,
                        scaling, BigDecimal.ONE, false, false, true));
                continue;
            }
            out.add(new CostItemResult(it.id(), it.concept(), it.type(), it.supplierId(), it.supplierName(), Money.internal(it.amount()), q,
                    original, Money.internal(original.multiply(factor)), scaling, factor, factor.compareTo(BigDecimal.ONE) != 0, false, false));
        }
        return out;
    }

    private static BigDecimal sumItems(List<CostItemResult> list) {
        BigDecimal t = BigDecimal.ZERO;
        for (CostItemResult r : list) if (!r.pending()) t = t.add(r.amount());
        return Money.internal(t);
    }

    /**
     * Materiales con su participación económica. Se suman los AUTOMATIC y MANUAL (en fabricación manual, sólo los
     * MANUAL); los INCLUDED e INFORMATIVE se describen sin exigir precio ni cantidad.
     */
    static List<MaterialResult> evaluateLines(List<MaterialLine> lines, BigDecimal linear, BigDecimal area, CostMethod method,
                                              boolean supplierSource, List<Issue> issues, List<Issue> warnings) {
        List<MaterialResult> out = new ArrayList<>();
        for (MaterialLine l : lines) {
            MaterialCostMode mode = l.mode();
            if (!mode.economic()) {
                BigDecimal q = l.quantity();
                String desc = mode == MaterialCostMode.INCLUDED
                        ? (l.includedIn() == null ? "Incluido en un presupuesto (no se suma)" : "Incluido en «" + l.includedIn() + "» (no se suma)")
                        : "Informativo: no interviene en el costo";
                out.add(new MaterialResult(l.materialId(), l.name(), l.typeName(), l.unitCode(), q, q, l.scaling(), null, null, desc, false,
                        l.costBasis(), mode, false, l.includedIn(), l.note()));
                continue;
            }
            boolean counts = !supplierSource && (method != CostMethod.MANUAL || mode == MaterialCostMode.MANUAL);
            if (!counts && !supplierSource) {
                warnings.add(new Issue("MATERIAL_NOT_COUNTED", "«" + l.name() + "» se calcula por cantidad, pero el producto usa costos manuales: no se suma. "
                        + "Cámbialo a Mixto para sumarlo o márcalo como incluido/informativo.", l.materialId()));
            }
            MaterialResult r = evaluate(l, linear, area, counts ? issues : new ArrayList<>());
            out.add(r.as(mode, counts || supplierSource, null, l.note()));
        }
        return out;
    }

    private static BigDecimal sumCounted(List<MaterialResult> list) {
        BigDecimal t = BigDecimal.ZERO;
        for (MaterialResult m : list) if (m.counted() && !m.pending()) t = t.add(m.amount());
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
     * Importe manual del material en este producto (p. ej. el precio del carpintero por mueble o una cubierta de mármol).
     * Es el importe completo del material en este producto; no modifica el precio global del material.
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
            issues.add(new Issue("PRODUCT_COST_PENDING", "Falta el importe de " + label + " en este mueble.", l.materialId()));
            return new MaterialResult(l.materialId(), l.name(), l.typeName(), null, one, one, scaling, null, null, null, true, CostBasis.PER_PRODUCT);
        }
        BigDecimal factor = switch (scaling) {
            case LINEAR -> linear;
            case AREA -> area;
            case FIXED -> one;
        };
        BigDecimal base = Money.internal(l.productCost());
        BigDecimal amount = Money.internal(base.multiply(factor));
        String desc = factor.compareTo(one) == 0 ? "Importe manual por mueble"
                : "Importe manual por mueble × " + factor.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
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


    // =================================================================== medidas personalizadas

    private record Adjusted(CustomResult result, List<MaterialResult> materials, List<CostItemResult> items) {}

    private Adjusted adjust(CustomRequest req, ProductData p, CustomConfig cfg, CostMethod costMethod, List<MaterialLine> lines,
                            List<CostItemLine> items, List<CostItemResult> baseItems, BigDecimal referenceCost, boolean supplierSource,
                            List<Issue> errors, List<Issue> costIssues, List<Issue> warnings) {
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
        List<CostItemResult> its = null;
        if (method == AdjustmentMethod.PROPORTIONAL) {
            // Regla de tres: costo × medida solicitada / medida original (sin redondear el factor antes).
            // Los importes capturados en la partida ya corresponden a la medida solicitada: no se escalan otra vez.
            BigDecimal overridden = BigDecimal.ZERO;
            for (CostItemResult r : baseItems) if (r.overridden()) overridden = overridden.add(r.amount());
            adjusted = Money.internal(referenceCost.subtract(overridden).multiply(target).divide(original, FACTOR_SCALE, RoundingMode.HALF_UP)
                    .add(overridden));
        } else {
            if (supplierSource) {
                errors.add(new Issue("METHOD_SOURCE_CONFLICT", "El ajuste por componentes requiere la composición de materiales como referencia, no el costo del proveedor.", null));
                return null;
            }
            BigDecimal area = BigDecimal.ONE;
            boolean needsArea = lines.stream().anyMatch(l -> l.scaling() == Scaling.AREA && l.mode().economic())
                    || items.stream().anyMatch(i -> i.scaling() == ItemScaling.AREA);
            if (needsArea) {
                BigDecimal ol = orig.length(), ow = orig.width();
                if (ol == null || ow == null || ol.signum() <= 0 || ow.signum() <= 0) {
                    errors.add(new Issue("AREA_NEEDS_DIMENSIONS", "Los conceptos por superficie requieren largo y ancho originales del producto.", null));
                    return null;
                }
                area = requested.length().multiply(requested.width()).divide(ol.multiply(ow), FACTOR_SCALE, RoundingMode.HALF_UP);
            }
            // Los faltantes de la medida original ya se reportaron; sólo se agregan los nuevos (conceptos de ajuste manual).
            mats = evaluateLines(lines, factor, area, costMethod, false, new ArrayList<>(), new ArrayList<>());
            List<Issue> itemIssues = new ArrayList<>();
            its = evaluateItems(items, factor, area, true, itemIssues);
            itemIssues.stream().filter(i -> "MANUAL_ITEM_NEEDS_AMOUNT".equals(i.code())).forEach(costIssues::add);
            adjusted = Money.internal(sumCounted(mats).add(sumItems(its)));
        }
        BigDecimal difference = Money.internal(adjusted.subtract(referenceCost));
        return new Adjusted(new CustomResult(dim, unit, original, target.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros(), factor, method,
                supplierSource ? ReferenceSource.SUPPLIER : ReferenceSource.MATERIALS, referenceCost, adjusted, difference, orig, requested), mats, its);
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
