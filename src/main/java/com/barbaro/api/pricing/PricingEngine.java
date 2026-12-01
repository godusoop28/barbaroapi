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
 *   <li>Producto y tamaño → costo base (el del tamaño si existe; si no, el del producto).</li>
 *   <li>Componentes y consumos (ya resueltos por tamaño en la entrada).</li>
 *   <li>Validación de opciones (errores previos del cargador) y de reglas aplicables.</li>
 *   <li>Sustituciones de material / reemplazos de componente.</li>
 *   <li>Incrementos fijos y variables.</li>
 *   <li>Costo de fabricación = base + costos especiales + sustituciones + incrementos.</li>
 *   <li>Embalaje y flete según su modalidad: incluido en costo, cargo independiente o absorbido.</li>
 *   <li>Costo total.</li>
 *   <li>Precio de venta (incremento sobre costo o margen sobre venta) o precio comercial fijo.</li>
 *   <li>Descuento autorizado.</li>
 *   <li>IVA.</li>
 *   <li>Importe final.</li>
 * </ol>
 *
 * <h3>Resolución de reglas por opción</h3>
 * Se buscan reglas cuyo objetivo coincide con la opción, su material o su rango comercial y cuyo
 * alcance es global, del producto o del producto+tamaño. Gana el nivel MÁS ESPECÍFICO
 * (alcance tamaño &gt; producto &gt; global; y dentro de él, opción &gt; material &gt; rango).
 * Si en ese nivel hay varias reglas, todas deben ser acumulables; si no, es una ambigüedad y el
 * cálculo se bloquea con un mensaje claro.
 */
@Component
public class PricingEngine {

    private static final BigDecimal ZERO = BigDecimal.ZERO;

    public PricingResult calculate(PricingInput in) {
        List<Issue> errors = new ArrayList<>(in.preErrors() == null ? List.of() : in.preErrors());
        List<Issue> warnings = new ArrayList<>();
        List<Step> steps = new ArrayList<>();
        ProductData p = in.product();
        SizeData size = in.size();
        int qty = Math.max(in.quantity(), 1);
        boolean fixedMode = p.pricingMode() == PricingMode.FIXED_PRICE;
        boolean hasSaleOverride = in.saleOverride() != null;
        boolean hasCostOverride = in.costOverride() != null;
        // Con precio especial de la configuración, faltas de reglas no bloquean el precio (sólo el costo es estimado).
        boolean lenientRules = hasSaleOverride || hasCostOverride;

        // ---- 1. Costo base / monto base
        BigDecimal baseCost = firstNonNull(size == null ? null : size.baseCost(), p.baseCost());
        BigDecimal fixedPrice = firstNonNull(size == null ? null : size.fixedPrice(), p.fixedPrice());
        BigDecimal ruleBase; // base sobre la que se aplican porcentajes "sobre costo base"
        if (fixedMode) {
            if (fixedPrice == null && !hasSaleOverride) {
                errors.add(new Issue("MISSING_FIXED_PRICE", "Falta el precio comercial fijo del producto" + sizeLabel(size) + ".", null));
            }
            ruleBase = Money.nz(fixedPrice);
            steps.add(new Step("PRICE", "Precio comercial fijo" + sizeLabel(size), null, Money.money(fixedPrice)));
            if (baseCost != null) steps.add(new Step("COST", "Costo base de fabricación" + sizeLabel(size), null, Money.money(baseCost)));
        } else {
            if (baseCost == null && !hasCostOverride && !hasSaleOverride) {
                errors.add(new Issue("MISSING_BASE_COST", "Falta el costo base de fabricación del producto" + sizeLabel(size) + ".", null));
            }
            ruleBase = Money.nz(baseCost);
            steps.add(new Step("COST", "Costo base de fabricación" + sizeLabel(size), null, Money.money(baseCost)));
        }
        BigDecimal special = Money.nz(p.specialCost());
        if (special.signum() > 0) steps.add(new Step("COST", "Costos especiales", null, Money.money(special)));

        // ---- 3–5. Reglas por opción seleccionada (sustituciones primero, después incrementos)
        BigDecimal substitutions = ZERO;
        BigDecimal increments = ZERO;
        List<Applied> applied = new ArrayList<>();
        for (AttributeSelection sel : in.selections()) {
            if (sel.option() == null) continue;
            List<RuleData> rules = resolveRules(in.rules(), sel.option(), p.id(), size == null ? null : size.id());
            String label = sel.attributeName() + ": " + sel.option().name();
            if (rules == null) {
                errors.add(new Issue("AMBIGUOUS_RULES", "Hay reglas de precio en conflicto para " + label
                        + ". Revisa las reglas de precios: sólo puede aplicar una, o todas deben ser acumulables.", sel.attributeId()));
                continue;
            }
            if (rules.isEmpty()) {
                ConsumptionData c = sel.consumption();
                boolean isStandard = c != null && c.includedInBase() && c.standardOption() != null
                        && c.standardOption().id().equals(sel.option().id());
                if (isStandard) {
                    steps.add(new Step("INFO", label, "Material estándar incluido en el costo base", ZERO.setScale(2)));
                } else if (sel.affectsPrice()) {
                    Issue issue = new Issue("MISSING_RULE", "Falta configurar la regla de precio para " + label + ".", sel.attributeId());
                    if (lenientRules) warnings.add(issue); else errors.add(issue);
                }
                continue;
            }
            for (RuleData r : rules) {
                Applied a = applyRule(r, sel, p, ruleBase, fixedMode, errors, lenientRules);
                if (a == null) continue;
                applied.add(a);
            }
        }
        applied.sort(Comparator.comparing((Applied a) -> a.substitution ? 0 : 1).thenComparing(a -> a.priority));
        for (Applied a : applied) {
            if (a.substitution) substitutions = substitutions.add(a.amount);
            else increments = increments.add(a.amount);
            steps.add(new Step(fixedMode ? "PRICE" : "COST", a.label, a.detail, Money.money(a.amount)));
        }

        // ---- 6. Costo de fabricación
        BigDecimal manufacturing;
        BigDecimal priceAdjustments = ZERO; // sólo en modo precio fijo
        if (fixedMode) {
            priceAdjustments = substitutions.add(increments);
            manufacturing = Money.nz(baseCost).add(special);
        } else {
            manufacturing = Money.nz(baseCost).add(special).add(substitutions).add(increments);
        }
        if (hasCostOverride) {
            manufacturing = in.costOverride();
            steps.add(new Step("COST", "Costo especial autorizado para esta configuración", null, Money.money(manufacturing)));
        }
        if (manufacturing.signum() < 0) {
            errors.add(new Issue("NEGATIVE_COST", "El costo calculado resultó negativo. Revisa las reglas de sustitución.", null));
            manufacturing = ZERO;
        }
        manufacturing = Money.internal(manufacturing);
        if (!fixedMode) steps.add(new Step("COST", "Costo de fabricación", null, Money.money(manufacturing)));

        // ---- 7. Embalaje y flete
        BigDecimal packaging = Money.nz(p.packagingCost());
        BigDecimal freight = Money.nz(p.freightCost());
        BigDecimal inCost = ZERO, absorbed = ZERO, sepPackaging = ZERO, sepFreight = ZERO;
        for (Charge ch : List.of(new Charge("Embalaje", packaging, p.packagingMode()), new Charge("Flete", freight, p.freightMode()))) {
            if (ch.amount.signum() == 0) continue;
            switch (ch.mode) {
                case IN_COST -> {
                    if (!fixedMode) inCost = inCost.add(ch.amount); else absorbed = absorbed.add(ch.amount);
                    steps.add(new Step("COST", ch.label + (fixedMode ? " (incluido en el precio fijo)" : " (incluido en el costo)"), null, Money.money(ch.amount)));
                }
                case ABSORBED -> {
                    absorbed = absorbed.add(ch.amount);
                    steps.add(new Step("COST", ch.label + " (absorbido por la empresa)", null, Money.money(ch.amount)));
                }
                case SEPARATE_CHARGE -> {
                    if (ch.label.equals("Embalaje")) sepPackaging = sepPackaging.add(ch.amount); else sepFreight = sepFreight.add(ch.amount);
                    steps.add(new Step("PRICE", ch.label + " (cargo independiente en la cotización)", null, Money.money(ch.amount)));
                }
            }
        }

        // ---- 8. Costo total
        BigDecimal costForPrice = Money.internal(manufacturing.add(inCost));
        BigDecimal totalCost = Money.internal(costForPrice.add(absorbed));
        steps.add(new Step("COST", "Costo total", null, Money.money(totalCost)));

        // ---- 9. Precio de venta
        MarkupStrategy strategy = p.markupStrategy() != null ? p.markupStrategy() : in.globalMarkupStrategy();
        BigDecimal pct = p.markupStrategy() != null ? p.markupPercent() : in.globalMarkupPercent();
        BigDecimal unitPrice;
        if (hasSaleOverride) {
            unitPrice = Money.money(in.saleOverride());
            steps.add(new Step("PRICE", "Precio especial autorizado para esta configuración", null, unitPrice));
            strategy = null;
            pct = null;
        } else if (fixedMode) {
            unitPrice = Money.money(Money.nz(fixedPrice).add(priceAdjustments));
            strategy = null;
            pct = null;
            steps.add(new Step("PRICE", "Precio unitario", "Precio fijo más ajustes por características", unitPrice));
        } else {
            if (strategy == null || pct == null) {
                errors.add(new Issue("MISSING_MARKUP", "Falta definir la estrategia de ganancia (incremento o margen) en Configuración comercial o en el producto.", null));
                unitPrice = Money.zero();
            } else if (strategy == MarkupStrategy.MARGIN_ON_SALE && pct.compareTo(Money.HUNDRED) >= 0) {
                errors.add(new Issue("INVALID_MARGIN", "El margen sobre venta debe ser menor a 100%.", null));
                unitPrice = Money.zero();
            } else {
                BigDecimal raw = strategy == MarkupStrategy.MARKUP_ON_COST
                        ? costForPrice.multiply(BigDecimal.ONE.add(pct.divide(Money.HUNDRED, 10, RoundingMode.HALF_UP)))
                        : costForPrice.divide(BigDecimal.ONE.subtract(pct.divide(Money.HUNDRED, 10, RoundingMode.HALF_UP)), 10, RoundingMode.HALF_UP);
                unitPrice = Money.money(raw);
                String how = strategy == MarkupStrategy.MARKUP_ON_COST
                        ? "Incremento de " + pct.stripTrailingZeros().toPlainString() + "% sobre el costo"
                        : "Margen de " + pct.stripTrailingZeros().toPlainString() + "% sobre el precio de venta";
                steps.add(new Step("PRICE", "Precio unitario", how, unitPrice));
            }
        }
        if (unitPrice.signum() < 0) {
            errors.add(new Issue("NEGATIVE_PRICE", "El precio calculado resultó negativo. Revisa los ajustes.", null));
            unitPrice = Money.zero();
        }

        // ---- 10. Descuento
        BigDecimal gross = Money.money(unitPrice.multiply(BigDecimal.valueOf(qty)));
        if (qty > 1) steps.add(new Step("PRICE", "Importe por " + qty + " piezas", null, gross));
        BigDecimal discount = discountAmount(gross, in.discountType(), in.discountValue(), errors);
        if (discount.signum() > 0) {
            String d = in.discountType() == DiscountType.PERCENT ? in.discountValue().stripTrailingZeros().toPlainString() + "%" : "monto fijo";
            steps.add(new Step("PRICE", "Descuento", d, discount.negate()));
        }
        BigDecimal net = gross.subtract(discount);
        steps.add(new Step("PRICE", "Subtotal", null, net));

        // ---- 11–12. IVA y total
        BigDecimal taxRate = Money.nz(in.taxRate());
        BigDecimal tax = Money.money(net.multiply(taxRate).divide(Money.HUNDRED, 10, RoundingMode.HALF_UP));
        steps.add(new Step("PRICE", "IVA " + taxRate.stripTrailingZeros().toPlainString() + "%", null, tax));
        BigDecimal total = net.add(tax);
        steps.add(new Step("PRICE", "Total", null, total));

        // ---- Utilidad bruta estimada (venta sin IVA − costo comparable; los cargos independientes se excluyen de ambos)
        BigDecimal lineCost = Money.money(totalCost.multiply(BigDecimal.valueOf(qty)));
        BigDecimal profit = net.subtract(lineCost);
        BigDecimal marginPct = net.signum() > 0 ? profit.multiply(Money.HUNDRED).divide(net, 2, RoundingMode.HALF_UP) : null;
        if (fixedMode && baseCost == null && !hasCostOverride) {
            profit = null;
            marginPct = null;
            warnings.add(new Issue("COST_UNKNOWN", "El producto no tiene costo base: no es posible estimar la utilidad.", null));
        }

        return new PricingResult(errors.isEmpty(), List.copyOf(errors), List.copyOf(warnings), List.copyOf(steps),
                p.pricingMode(), Money.money(baseCost), Money.money(substitutions), Money.money(increments),
                Money.money(manufacturing), Money.money(packaging), p.packagingMode(), Money.money(freight), p.freightMode(),
                Money.money(costForPrice), Money.money(totalCost), strategy, pct, unitPrice, qty, gross, discount, net,
                taxRate, tax, total,
                Money.money(sepFreight.multiply(BigDecimal.valueOf(qty))), Money.money(sepPackaging.multiply(BigDecimal.valueOf(qty))),
                profit, marginPct);
    }

    // =================================================================== reglas

    /**
     * Devuelve las reglas aplicables del nivel más específico; lista vacía si no hay;
     * null si hay ambigüedad (varias reglas en el mismo nivel y alguna no acumulable).
     */
    static List<RuleData> resolveRules(List<RuleData> all, OptionData opt, Long productId, Long sizeId) {
        int best = -1;
        List<RuleData> bestRules = new ArrayList<>();
        for (RuleData r : all) {
            if (r.productId() != null && !r.productId().equals(productId)) continue;
            if (r.sizeId() != null && !r.sizeId().equals(sizeId)) continue;
            int target = switch (r.targetType()) {
                case OPTION -> r.targetId().equals(opt.id()) ? 2 : -1;
                case MATERIAL -> opt.materialId() != null && r.targetId().equals(opt.materialId()) ? 1 : -1;
                case GRADE -> opt.gradeId() != null && r.targetId().equals(opt.gradeId()) ? 0 : -1;
            };
            if (target < 0) continue;
            int scope = r.sizeId() != null ? 2 : r.productId() != null ? 1 : 0;
            int score = scope * 10 + target;
            if (score > best) {
                best = score;
                bestRules = new ArrayList<>(List.of(r));
            } else if (score == best) {
                bestRules.add(r);
            }
        }
        if (bestRules.size() > 1 && bestRules.stream().anyMatch(r -> !r.stackable())) return null;
        bestRules.sort(Comparator.comparingInt(RuleData::priority));
        return bestRules;
    }

    private record Applied(boolean substitution, int priority, String label, String detail, BigDecimal amount) {}

    private record Charge(String label, BigDecimal amount, ChargeMode mode) {}

    private Applied applyRule(RuleData r, AttributeSelection sel, ProductData p, BigDecimal ruleBase, boolean fixedMode,
                              List<Issue> errors, boolean lenient) {
        OptionData opt = sel.option();
        ConsumptionData c = sel.consumption();
        String label = sel.attributeName() + ": " + opt.name();
        BigDecimal v = Money.nz(r.value());
        String pctTxt = v.stripTrailingZeros().toPlainString() + "%";
        switch (r.ruleType()) {
            case NO_CHANGE -> {
                return new Applied(false, r.priority(), label, "Sin incremento", ZERO);
            }
            case FIXED_AMOUNT -> {
                return new Applied(false, r.priority(), label, "Incremento fijo", Money.internal(v));
            }
            case PERCENTAGE -> {
                if (r.baseType() == BaseType.COMPONENT) {
                    BigDecimal comp = p.components() == null ? null : p.components().get(r.componentType());
                    if (comp == null) {
                        fail(errors, lenient, "MISSING_COMPONENT", "La regla «" + r.name() + "» se aplica sobre el componente "
                                + componentName(r.componentType()) + ", pero el producto no tiene ese componente en su desglose de costos.", sel);
                        return null;
                    }
                    return new Applied(false, r.priority(), label, "+" + pctTxt + " sobre componente " + componentName(r.componentType()),
                            Money.percentOf(comp, v));
                }
                String baseName = fixedMode ? "precio fijo" : "costo base";
                return new Applied(false, r.priority(), label, "+" + pctTxt + " sobre " + baseName, Money.percentOf(ruleBase, v));
            }
            case PER_UNIT -> {
                if (c == null) {
                    fail(errors, lenient, "MISSING_CONSUMPTION", "Falta el consumo de " + sel.attributeName() + " para este producto/tamaño (necesario para la regla «" + r.name() + "»).", sel);
                    return null;
                }
                if (r.unitCode() != null && !r.unitCode().equals(c.unitCode())) {
                    fail(errors, lenient, "UNIT_MISMATCH", "La regla «" + r.name() + "» está definida por " + r.unitCode()
                            + " pero el consumo está en " + c.unitCode() + ".", sel);
                    return null;
                }
                BigDecimal amount = Money.internal(c.quantity().multiply(v));
                return new Applied(false, r.priority(), label,
                        c.quantity().stripTrailingZeros().toPlainString() + " " + c.unitCode() + " × $" + Money.money(v).toPlainString(), amount);
            }
            case PERCENT_OF_UNIT_PRICE -> {
                if (c == null) {
                    fail(errors, lenient, "MISSING_CONSUMPTION", "Falta el consumo de " + sel.attributeName() + " para este producto/tamaño.", sel);
                    return null;
                }
                OptionData ref = c.standardOption() != null && c.standardOption().materialUnitPrice() != null ? c.standardOption() : opt;
                if (ref.materialUnitPrice() == null) {
                    fail(errors, lenient, "MISSING_MATERIAL_PRICE", "No hay precio por unidad de material de referencia para la regla «" + r.name() + "».", sel);
                    return null;
                }
                BigDecimal amount = Money.percentOf(c.quantity().multiply(ref.materialUnitPrice()), v);
                return new Applied(false, r.priority(), label, "+" + pctTxt + " sobre " + c.quantity().stripTrailingZeros().toPlainString()
                        + " " + c.unitCode() + " × $" + Money.money(ref.materialUnitPrice()).toPlainString() + " (" + ref.name() + ")", amount);
            }
            case MATERIAL_SUBSTITUTION -> {
                if (c == null) {
                    fail(errors, lenient, "MISSING_CONSUMPTION", "Falta el consumo de " + sel.attributeName() + " para calcular la sustitución de material.", sel);
                    return null;
                }
                if (opt.materialUnitPrice() == null) {
                    fail(errors, lenient, "MISSING_MATERIAL", "La opción " + opt.name() + " debe estar vinculada a un material con precio para sustituir su costo.", sel);
                    return null;
                }
                BigDecimal selected = c.quantity().multiply(opt.materialUnitPrice());
                if (c.includedInBase()) {
                    OptionData std = c.standardOption();
                    if (std == null || std.materialUnitPrice() == null) {
                        fail(errors, lenient, "MISSING_STANDARD", "El consumo de " + sel.attributeName() + " indica que el material estándar está incluido, pero el material estándar no tiene precio.", sel);
                        return null;
                    }
                    BigDecimal standard = c.quantity().multiply(std.materialUnitPrice());
                    return new Applied(true, r.priority(), label, "Diferencia vs. " + std.name() + " incluido: "
                            + c.quantity().stripTrailingZeros().toPlainString() + " " + c.unitCode() + " × ($"
                            + Money.money(opt.materialUnitPrice()).toPlainString() + " − $" + Money.money(std.materialUnitPrice()).toPlainString() + ")",
                            Money.internal(selected.subtract(standard)));
                }
                return new Applied(true, r.priority(), label, "Costo completo del material: " + c.quantity().stripTrailingZeros().toPlainString()
                        + " " + c.unitCode() + " × $" + Money.money(opt.materialUnitPrice()).toPlainString(), Money.internal(selected));
            }
            case REPLACE_COMPONENT -> {
                BigDecimal comp = p.components() == null ? null : p.components().get(r.componentType());
                if (comp == null) {
                    fail(errors, lenient, "MISSING_COMPONENT", "La regla «" + r.name() + "» reemplaza el componente "
                            + componentName(r.componentType()) + ", que no existe en el desglose del producto.", sel);
                    return null;
                }
                return new Applied(true, r.priority(), label, "Reemplaza componente " + componentName(r.componentType())
                        + " ($" + Money.money(comp).toPlainString() + " → $" + Money.money(v).toPlainString() + ")", Money.internal(v.subtract(comp)));
            }
            default -> {
                return null;
            }
        }
    }

    private static void fail(List<Issue> errors, boolean lenient, String code, String msg, AttributeSelection sel) {
        if (!lenient) errors.add(new Issue(code, msg, sel.attributeId()));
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

    static String componentName(ComponentType t) {
        if (t == null) return "";
        return switch (t) {
            case WOOD -> "Madera";
            case UPHOLSTERY -> "Tapicería";
            case LABOR -> "Mano de obra";
            case HARDWARE -> "Herrería/herrajes";
            case STONE -> "Piedra (mármol/cantera)";
            case FINISH -> "Acabado";
            case OTHER -> "Otro";
        };
    }

    private static String sizeLabel(SizeData s) {
        return s == null ? "" : " (" + s.name() + ")";
    }

    private static BigDecimal firstNonNull(BigDecimal a, BigDecimal b) {
        return a != null ? a : b;
    }
}
