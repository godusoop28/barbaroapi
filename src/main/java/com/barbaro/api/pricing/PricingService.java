package com.barbaro.api.pricing;

import com.barbaro.api.audit.AuditService;
import com.barbaro.api.categories.Category;
import com.barbaro.api.categories.CategoryRepository;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.Codes;
import com.barbaro.api.common.Money;
import com.barbaro.api.common.PageResponse;
import com.barbaro.api.common.Pagination;
import com.barbaro.api.materials.Material;
import com.barbaro.api.materials.MaterialRepository;
import com.barbaro.api.materials.MaterialType;
import com.barbaro.api.materials.MaterialTypeRepository;
import com.barbaro.api.products.Dimensions;
import com.barbaro.api.products.Product;
import com.barbaro.api.products.ProductCostItem;
import com.barbaro.api.products.ProductCostItemRepository;
import com.barbaro.api.products.ProductMaterial;
import com.barbaro.api.products.ProductMaterialRepository;
import com.barbaro.api.products.ProductRepository;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import com.barbaro.api.settings.CompanySettings;
import com.barbaro.api.settings.SettingsService;
import com.barbaro.api.suppliers.Supplier;
import com.barbaro.api.suppliers.SupplierRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.barbaro.api.pricing.PricingDtos.*;
import static com.barbaro.api.pricing.PricingModel.*;

/**
 * Carga desde PostgreSQL la composición del producto, los materiales y sus reglas, y delega en el motor
 * (fuente de verdad de todos los cálculos). Filtra la respuesta según los permisos del usuario.
 */
@Service
public class PricingService {
    public static final String ESTIMATE_NOTICE = "Medidas especiales: el costo es una estimación proporcional basada en la medida original, no una cotización confirmada por el proveedor.";
    private static final Set<RuleType> ACTIVE_RULE_TYPES = EnumSet.of(RuleType.UNIT_PRICE, RuleType.PERCENTAGE, RuleType.FIXED_AMOUNT,
            RuleType.PER_UNIT, RuleType.NO_CHANGE);

    private final PricingEngine engine;
    private final PricingRuleRepository rules;
    private final MaterialRepository materials;
    private final MaterialTypeRepository types;
    private final ProductRepository products;
    private final ProductMaterialRepository composition;
    private final CategoryRepository categories;
    private final SettingsService settings;
    private final AuditService audit;
    private final ProductCostItemRepository costItems;
    private final SupplierRepository suppliers;

    public PricingService(PricingEngine engine, PricingRuleRepository rules, MaterialRepository materials, MaterialTypeRepository types,
                          ProductRepository products, ProductMaterialRepository composition, CategoryRepository categories,
                          SettingsService settings, AuditService audit, ProductCostItemRepository costItems, SupplierRepository suppliers) {
        this.costItems = costItems;
        this.suppliers = suppliers;
        this.engine = engine;
        this.rules = rules;
        this.materials = materials;
        this.types = types;
        this.products = products;
        this.composition = composition;
        this.categories = categories;
        this.settings = settings;
        this.audit = audit;
    }

    // =================================================================== cálculo

    /** baseline: cálculo a medidas originales (sólo cuando se solicitaron medidas personalizadas o personalización). */
    public record Calculation(Product product, Category category, List<ProductMaterial> composition, PricingResult result,
                              PricingResult baseline, List<MaterialLine> lines, List<CostItemLine> items) {
        public Calculation(Product product, Category category, List<ProductMaterial> composition, PricingResult result, PricingResult baseline) {
            this(product, category, composition, result, baseline, List.of(), List.of());
        }
    }

    @Transactional(readOnly = true)
    public Calculation compute(CalculateRequest req) {
        Product p = products.findById(req.productId()).orElseThrow(() -> ApiException.notFound("El producto"));
        List<ProductMaterial> comp = composition.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        List<ProductCostItem> pci = costItems.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        CompanySettings s = settings.entity();
        boolean applyTax = req.applyTax() == null || req.applyTax();
        int qty = req.quantity() == null ? 1 : req.quantity();
        LineOverrides ov = req.overrides() == null || req.overrides().isEmpty() ? null : req.overrides();
        if (ov != null) checkOverridePermissions(ov);
        List<MaterialLine> baseLines = lines(p.getId(), comp, pci);
        List<CostItemLine> baseItems = itemLines(pci);
        List<MaterialLine> lines = ov == null ? baseLines : applyMaterialOverrides(p.getId(), baseLines, ov.materials());
        List<CostItemLine> items = ov == null ? baseItems : applyItemOverrides(baseItems, ov.costItems());
        CustomRequest custom = req.customDimensions() == null ? null : req.customDimensions().toModel();
        PricingResult result = engine.calculate(new PricingInput(productData(p), lines, items, custom, strategy(s.getMarkupStrategy()),
                s.getMarkupPercent(), applyTax, s.getTaxRate(), qty, req.discountType(), req.discountValue(),
                ov == null ? null : ov.customPriceMode(), ov == null ? null : ov.specialUnitPrice()));
        PricingResult baseline = custom == null && ov == null ? null : engine.calculate(new PricingInput(productData(p), baseLines, baseItems,
                null, strategy(s.getMarkupStrategy()), s.getMarkupPercent(), applyTax, s.getTaxRate(), 1, null, null, null, null));
        if (!p.isActive()) {
            List<Issue> errs = new ArrayList<>(result.errors());
            errs.add(0, new Issue("PRODUCT_INACTIVE", "El producto " + p.getBaseCode() + " está inactivo.", null));
            result = withErrors(result, errs);
        }
        return new Calculation(p, categories.findById(p.getCategoryId()).orElse(null), comp, result, baseline, lines, items);
    }

    /** Costos de la partida: sólo con COSTS_VIEW. Precio especial: con autorización de descuentos o de precios. */
    private static void checkOverridePermissions(LineOverrides ov) {
        boolean costChanges = ov.costItems() != null && !ov.costItems().isEmpty()
                || ov.materials() != null && ov.materials().stream().anyMatch(m -> m.quantity() != null);
        if (costChanges) CurrentUser.require(Perms.COSTS_VIEW);
        if (ov.specialUnitPrice() != null || ov.customPriceMode() == CustomPriceMode.SPECIAL) {
            if (!CurrentUser.has(Perms.QUOTATIONS_DISCOUNT) && !CurrentUser.has(Perms.PRICING_MANAGE)) {
                throw ApiException.forbidden("No tienes autorización para establecer un precio especial.");
            }
        }
    }

    /**
     * Sustitución de material (p. ej. otra tela) y consumos ajustados de la partida. El material sustituto reemplaza
     * al original: su costo sustituye al anterior (no se suman ambos). Un consumo ajustado ya corresponde a la medida
     * solicitada, por lo que no se vuelve a escalar.
     */
    private List<MaterialLine> applyMaterialOverrides(Long productId, List<MaterialLine> base, List<MaterialOverride> ovs) {
        if (ovs == null || ovs.isEmpty()) return base;
        Map<Long, MaterialOverride> byMaterial = new HashMap<>();
        for (MaterialOverride o : ovs) {
            if (base.stream().noneMatch(l -> l.materialId().equals(o.materialId()))) {
                throw ApiException.field("overrides", "Un material personalizado no pertenece al producto.");
            }
            if (byMaterial.put(o.materialId(), o) != null) throw ApiException.field("overrides", "Un material está repetido en la personalización.");
        }
        Set<Long> replacementIds = ovs.stream().map(MaterialOverride::replacementMaterialId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Material> repl = materials.findAllById(replacementIds).stream().collect(Collectors.toMap(Material::getId, Function.identity()));
        Map<Long, String> typeNames = types.findAll().stream().collect(Collectors.toMap(MaterialType::getId, MaterialType::getName));
        Map<Long, PricingRule> rulesByMaterial = ruleMap(productId, replacementIds);
        List<MaterialLine> out = new ArrayList<>();
        for (MaterialLine l : base) {
            MaterialOverride o = byMaterial.get(l.materialId());
            if (o == null) {
                out.add(l);
                continue;
            }
            MaterialLine n = l;
            if (o.replacementMaterialId() != null && !o.replacementMaterialId().equals(l.materialId())) {
                Material m = repl.get(o.replacementMaterialId());
                if (m == null) throw ApiException.field("overrides", "El material sustituto no existe.");
                if (!m.isActive()) throw ApiException.field("overrides", "El material «" + m.getName() + "» está inactivo.");
                if (base.stream().anyMatch(x -> x.materialId().equals(m.getId()))) {
                    throw ApiException.field("overrides", "«" + m.getName() + "» ya forma parte del producto.");
                }
                PricingRule r = rulesByMaterial.get(m.getId());
                String unit = o.quantity() != null ? m.getUnitCode() : l.unitCode();
                n = new MaterialLine(m.getId(), m.getName(), typeNames.get(m.getMaterialTypeId()), unit, m.getUnitCode(), l.quantity(), l.scaling(),
                        m.getUnitPrice(), m.isActive(), r == null ? null : r.toData(), l.costBasis(), l.productCost(), l.mode(), l.includedIn(),
                        "Sustituye a «" + l.name() + "»");
            }
            if (o.quantity() != null) {
                n = new MaterialLine(n.materialId(), n.name(), n.typeName(), n.materialUnitCode() == null ? n.unitCode() : n.materialUnitCode(),
                        n.materialUnitCode(), o.quantity(), Scaling.FIXED, n.materialUnitPrice(), n.materialActive(), n.rule(), n.costBasis(),
                        n.productCost(), n.mode(), n.includedIn(), n.note() == null ? "Consumo ajustado en la cotización" : n.note() + " · consumo ajustado");
            }
            out.add(n);
        }
        return out;
    }

    private static List<CostItemLine> applyItemOverrides(List<CostItemLine> base, List<CostItemOverride> ovs) {
        if (ovs == null || ovs.isEmpty()) return base;
        Map<Long, BigDecimal> amounts = new HashMap<>();
        for (CostItemOverride o : ovs) {
            if (base.stream().noneMatch(i -> i.id() != null && i.id().equals(o.costItemId()))) {
                throw ApiException.field("overrides", "Un concepto de costo personalizado no pertenece al producto.");
            }
            amounts.put(o.costItemId(), o.amount());
        }
        return base.stream().map(i -> amounts.containsKey(i.id())
                ? new CostItemLine(i.id(), i.concept(), i.type(), i.supplierId(), i.supplierName(), i.amount(), i.quantity(), i.scaling(), amounts.get(i.id()))
                : i).toList();
    }

    /** Resumen a medidas originales (ficha de producto, listados). */
    @Transactional(readOnly = true)
    public PricingResult summary(Product p, List<ProductMaterial> comp) {
        return summary(p, comp, costItems.findByProductIdOrderBySortOrderAscIdAsc(p.getId()));
    }

    @Transactional(readOnly = true)
    public PricingResult summary(Product p, List<ProductMaterial> comp, List<ProductCostItem> items) {
        CompanySettings s = settings.entity();
        List<ProductCostItem> sorted = items.stream().sorted(Comparator.comparingInt(ProductCostItem::getSortOrder).thenComparing(ProductCostItem::getId)).toList();
        return engine.calculate(new PricingInput(productData(p), lines(p.getId(), comp, sorted), itemLines(sorted), null,
                strategy(s.getMarkupStrategy()), s.getMarkupPercent(), false, s.getTaxRate(), 1, null, null, null, null));
    }

    @Transactional(readOnly = true)
    public PricingResponse calculate(CalculateRequest req) {
        if (req.discountValue() != null && req.discountValue().signum() > 0) CurrentUser.require(Perms.QUOTATIONS_DISCOUNT);
        return toResponse(compute(req));
    }

    /** Respuesta filtrada por permisos: sin COSTS_VIEW no se entregan costos ni pasos internos. */
    public static PricingResponse toResponse(Calculation c) {
        boolean costs = CurrentUser.has(Perms.COSTS_VIEW);
        boolean profits = CurrentUser.has(Perms.PROFITS_VIEW);
        PricingResult r = c.result();
        Product p = c.product();
        List<Step> steps = r.steps().stream().filter(s -> costs || !"COST".equals(s.kind())).toList();
        CustomResult cr = r.custom();
        CostDetail cost = costs ? new CostDetail(r.materialsCost(), r.manufacturingCost(), r.packagingCost(), r.packagingMode(),
                r.freightCost(), r.freightMode(), r.costForPrice(), r.costKnown() ? r.totalCost() : null, r.markupStrategy(), r.markupPercent(),
                profits ? r.estimatedProfit() : null, profits ? r.estimatedMarginPercent() : null, r.materials(),
                cr != null ? cr.source() : (p.isCustomDimensionsEnabled() ? p.getReferenceCostSource() : ReferenceSource.MATERIALS),
                cr == null ? null : Money.money(cr.referenceCost()), cr == null ? null : Money.money(cr.adjustedCost()),
                cr == null ? null : Money.money(cr.difference()), r.costMethod(), r.costKnown(), r.costItems(), r.costItemsCost(),
                r.logisticsCost(), r.logisticsMode(), r.suggestedPrice(), profits ? r.estimatedMarkupPercent() : null) : null;
        BigDecimal original = c.baseline() == null ? null : (c.baseline().valid() ? c.baseline().unitPrice() : null);
        BigDecimal diff = original == null || !r.valid() ? null : r.unitPrice().subtract(original);
        List<MaterialChoice> mats = r.materials().stream().map(m -> new MaterialChoice(m.materialId(), m.name(), m.typeName(), null,
                m.unitCode(), m.quantity(), m.costMode(), m.note())).toList();
        List<CostItemChoice> items = costs ? r.costItems().stream().map(i -> new CostItemChoice(i.id(), i.concept(), i.supplierName(),
                i.amount(), i.scaling(), i.overridden())).toList() : List.of();
        List<Issue> warnings = costs ? r.warnings() : r.warnings().stream().filter(w -> PUBLIC_WARNINGS.contains(w.code())).toList();
        return new PricingResponse(r.valid(), r.errors(), warnings, p.getId(), p.getBaseCode(),
                c.category() == null ? null : c.category().getName(), Dimensions.of(p), Dimensions.manufacturingTime(p),
                customDto(cr), original, r.unitPrice(), diff, r.quantity(), r.grossAmount(), r.discountAmount(), r.netAmount(),
                r.applyTax(), r.taxRate(), r.taxAmount(), r.total(), r.separateFreight(), r.separatePackaging(), steps, cost,
                cr == null ? null : ESTIMATE_NOTICE, r.priceMethod(), r.priceSource(), r.manualPrice(), mats, items);
    }

    /** Advertencias que ventas puede ver (no revelan costos). */
    private static final Set<String> PUBLIC_WARNINGS = Set.of("COST_PENDING");

    public static CustomDimensionsDto customDto(CustomResult cr) {
        if (cr == null) return null;
        return new CustomDimensionsDto(cr.referenceDimension(), cr.unit(), cr.originalMeasure(), cr.requestedMeasure(), cr.factor(),
                cr.method(), Dimensions.of(cr.originalDimensions(), cr.unit()), Dimensions.of(cr.requestedDimensions(), cr.unit()),
                cr.requestedDimensions());
    }

    @Transactional(readOnly = true)
    public CompositionPreview preview(CompositionPreviewRequest req) {
        Set<Long> seen = new HashSet<>();
        List<ProductMaterial> comp = new ArrayList<>();
        List<CostItemDraft> drafts = req.costItems() == null ? List.of() : req.costItems();
        Map<Long, String> supNames = suppliers.findAllById(drafts.stream().map(CostItemDraft::supplierId).filter(Objects::nonNull).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Supplier::getId, Supplier::getTradeName));
        List<CostItemLine> items = new ArrayList<>();
        for (CostItemDraft d : drafts) {
            String concept = d.concept() == null || d.concept().isBlank()
                    ? (d.supplierId() != null ? supNames.getOrDefault(d.supplierId(), "Presupuesto de proveedor") : "Costo de fabricación") : d.concept().trim();
            items.add(new CostItemLine(null, concept, d.costType(), d.supplierId(), supNames.get(d.supplierId()), d.amount(), d.quantity(), d.scaling()));
        }
        Map<Integer, String> includedNames = new HashMap<>();
        for (int k = 0; k < items.size(); k++) includedNames.put(k, items.get(k).concept());
        List<String> included = new ArrayList<>();
        int i = 0;
        for (CompositionItem it : req.materials()) {
            if (!seen.add(it.materialId())) throw ApiException.field("materials", "Un material está repetido.");
            Material m = materials.findById(it.materialId()).orElseThrow(() -> ApiException.field("materials", "Un material no existe."));
            ProductMaterial pm = new ProductMaterial();
            pm.setMaterialId(m.getId());
            MaterialCostMode mode = mode(it.costMode(), it.costBasis(), m);
            pm.applyMode(mode);
            pm.setQuantity(mode == MaterialCostMode.MANUAL ? null : it.quantity());
            pm.setProductCost(mode == MaterialCostMode.MANUAL ? it.productCost() : null);
            pm.setUnitCode(m.getUnitCode());
            pm.setScaling(it.scaling() == null ? Scaling.LINEAR : it.scaling());
            pm.setSortOrder(i++);
            comp.add(pm);
            included.add(mode == MaterialCostMode.INCLUDED && it.includedInCostItemIndex() != null ? includedNames.get(it.includedInCostItemIndex()) : null);
        }
        List<MaterialLine> base = lines(req.productId(), comp, List.of());
        List<MaterialLine> lines = new ArrayList<>();
        for (int k = 0; k < base.size(); k++) {
            MaterialLine l = base.get(k);
            lines.add(new MaterialLine(l.materialId(), l.name(), l.typeName(), l.unitCode(), l.materialUnitCode(), l.quantity(), l.scaling(),
                    l.materialUnitPrice(), l.materialActive(), l.rule(), l.costBasis(), l.productCost(), l.costMode(), included.get(k), null));
        }
        CompanySettings s = settings.entity();
        ProductData pd = new ProductData(req.productId(), "el producto", req.markupStrategy(), req.markupStrategy() == null ? null : req.markupPercent(),
                Money.nz(req.packagingCost()), req.packagingMode() == null ? ChargeMode.IN_COST : req.packagingMode(),
                Money.nz(req.freightCost()), req.freightMode() == null ? ChargeMode.IN_COST : req.freightMode(),
                Money.nz(req.logisticsCost()), req.logisticsMode() == null ? ChargeMode.IN_COST : req.logisticsMode(), "cm", null, null,
                req.costMethod() == null ? CostMethod.AUTOMATIC : req.costMethod(), req.priceMethod() == null ? PriceMethod.AUTOMATIC : req.priceMethod(),
                req.manualPrice());
        PricingResult r = engine.calculate(new PricingInput(pd, lines, items, null, strategy(s.getMarkupStrategy()),
                s.getMarkupPercent(), false, s.getTaxRate(), 1, null, null, null, null));
        boolean profits = CurrentUser.has(Perms.PROFITS_VIEW);
        boolean empty = comp.isEmpty() && items.isEmpty();
        List<Issue> errs = r.errors().stream().filter(e -> !"NO_COMPOSITION".equals(e.code()) && !"NO_COST_ITEMS".equals(e.code())).toList();
        return new CompositionPreview(errs.isEmpty() && !empty && r.valid(), errs, r.materials(), comp.size(), r.materialsCost(),
                r.manufacturingCost(), r.costKnown() ? r.totalCost() : null, r.markupStrategy(), r.markupPercent(), r.valid() ? r.unitPrice() : null,
                r.warnings(), r.costMethod(), r.priceMethod(), r.costKnown() && !empty, r.costItems(), r.costItemsCost(), r.logisticsCost(),
                r.packagingCost(), r.freightCost(), r.suggestedPrice(), r.valid() ? r.unitPrice() : null,
                profits ? r.estimatedProfit() : null, profits ? r.estimatedMarkupPercent() : null, profits ? r.estimatedMarginPercent() : null);
    }

    /** Participación económica: la indicada; si no, la histórica (cost_basis) o la del tipo de material. */
    public MaterialCostMode mode(MaterialCostMode requested, CostBasis basis, Material m) {
        if (requested != null) return requested;
        CostBasis b = basis != null ? basis : types.findById(m.getMaterialTypeId()).map(MaterialType::getCostBasis).orElse(CostBasis.PER_UNIT);
        return b == CostBasis.PER_PRODUCT ? MaterialCostMode.MANUAL : MaterialCostMode.AUTOMATIC;
    }

    // =================================================================== carga

    public static ProductData productData(Product p) {
        return new ProductData(p.getId(), p.getBaseCode(), strategy(p.getMarkupStrategy()), p.getMarkupPercent(),
                Money.nz(p.getPackagingCost()), ChargeMode.valueOf(p.getPackagingMode().name()),
                Money.nz(p.getFreightCost()), ChargeMode.valueOf(p.getFreightMode().name()),
                Money.nz(p.getLogisticsCost()), ChargeMode.valueOf(p.getLogisticsMode().name()), p.getDimensionUnit(),
                new Dims(p.getLength(), p.getWidth(), p.getHeight(), p.getDiameter()),
                new CustomConfig(p.isCustomDimensionsEnabled(), p.getReferenceDimension(), p.getAdjustmentMethod(),
                        p.getReferenceCostSource(), p.getSupplierReferenceCost(), p.getCustomMinMeasure(), p.getCustomMaxMeasure()),
                p.getCostMethod(), p.getPriceMethod(), p.getManualPrice());
    }

    /** Conceptos activos de presupuesto con el nombre de su proveedor. */
    public List<CostItemLine> itemLines(List<ProductCostItem> items) {
        List<ProductCostItem> active = items.stream().filter(ProductCostItem::isActive).toList();
        if (active.isEmpty()) return List.of();
        Map<Long, String> names = suppliers.findAllById(active.stream().map(ProductCostItem::getSupplierId).filter(Objects::nonNull).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Supplier::getId, Supplier::getTradeName));
        return active.stream().map(i -> new CostItemLine(i.getId(), i.getConcept(), i.getCostType(), i.getSupplierId(),
                i.getSupplierId() == null ? null : names.get(i.getSupplierId()), i.getAmount(), i.getQuantity(), i.getScaling())).toList();
    }

    public List<MaterialLine> lines(Long productId, List<ProductMaterial> comp) {
        return lines(productId, comp, productId == null ? List.of() : costItems.findByProductIdOrderBySortOrderAscIdAsc(productId));
    }

    private Map<Long, PricingRule> ruleMap(Long productId, Collection<Long> ids) {
        Map<Long, PricingRule> ruleByMaterial = new HashMap<>();
        if (ids.isEmpty()) return ruleByMaterial;
        for (PricingRule r : rules.findForMaterials(productId == null ? -1L : productId, ids)) {
            PricingRule current = ruleByMaterial.get(r.getMaterialId());
            if (current == null || (current.getProductId() == null && r.getProductId() != null)) ruleByMaterial.put(r.getMaterialId(), r);
        }
        return ruleByMaterial;
    }

    /** Líneas del motor: material + regla aplicable (la del producto tiene prioridad sobre la global) + participación económica. */
    public List<MaterialLine> lines(Long productId, List<ProductMaterial> comp, List<ProductCostItem> items) {
        if (comp.isEmpty()) return List.of();
        Set<Long> ids = comp.stream().map(ProductMaterial::getMaterialId).collect(Collectors.toSet());
        Map<Long, Material> mats = materials.findAllById(ids).stream().collect(Collectors.toMap(Material::getId, Function.identity()));
        Map<Long, String> typeNames = types.findAllById(mats.values().stream().map(Material::getMaterialTypeId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(MaterialType::getId, MaterialType::getName));
        Map<Long, PricingRule> ruleByMaterial = ruleMap(productId, ids);
        Map<Long, String> concepts = items.stream().collect(Collectors.toMap(ProductCostItem::getId, ProductCostItem::getConcept, (a, b) -> a));
        List<MaterialLine> out = new ArrayList<>();
        for (ProductMaterial pm : comp) {
            Material m = mats.get(pm.getMaterialId());
            if (m == null) continue;
            PricingRule r = ruleByMaterial.get(m.getId());
            MaterialCostMode mode = pm.getCostMode() != null ? pm.getCostMode()
                    : pm.getCostBasis() == CostBasis.PER_PRODUCT ? MaterialCostMode.MANUAL : MaterialCostMode.AUTOMATIC;
            out.add(new MaterialLine(m.getId(), m.getName(), typeNames.get(m.getMaterialTypeId()), pm.getUnitCode(), m.getUnitCode(),
                    pm.getQuantity(), pm.getScaling(), m.getUnitPrice(), m.isActive(), r == null ? null : r.toData(),
                    pm.getCostBasis(), pm.getProductCost(), mode,
                    pm.getIncludedInCostItemId() == null ? null : concepts.get(pm.getIncludedInCostItemId()), null));
        }
        return out;
    }

    /** Precio efectivo por unidad de un material con su regla global (para la pantalla de materiales). */
    public Map<Long, MaterialResult> effectivePrices(List<Material> list) {
        if (list.isEmpty()) return Map.of();
        Map<Long, PricingRule> global = new HashMap<>();
        for (PricingRule r : rules.findForMaterials(-1L, list.stream().map(Material::getId).toList())) {
            if (r.getProductId() == null) global.put(r.getMaterialId(), r);
        }
        Map<Long, MaterialResult> out = new HashMap<>();
        for (Material m : list) {
            PricingRule r = global.get(m.getId());
            MaterialLine l = new MaterialLine(m.getId(), m.getName(), null, m.getUnitCode(), m.getUnitCode(), BigDecimal.ONE,
                    Scaling.FIXED, m.getUnitPrice(), true, r == null ? null : r.toData());
            out.put(m.getId(), PricingEngine.evaluate(l, BigDecimal.ONE, BigDecimal.ONE, new ArrayList<>()));
        }
        return out;
    }

    static MarkupStrategy strategy(String s) {
        return s == null ? null : MarkupStrategy.valueOf(s);
    }

    private static PricingResult withErrors(PricingResult r, List<Issue> errs) {
        return new PricingResult(false, List.copyOf(errs), r.warnings(), r.steps(), r.materials(), r.materialsCost(), r.manufacturingCost(),
                r.packagingCost(), r.packagingMode(), r.freightCost(), r.freightMode(), r.costForPrice(), r.totalCost(), r.markupStrategy(),
                r.markupPercent(), r.unitPrice(), r.quantity(), r.grossAmount(), r.discountAmount(), r.netAmount(), r.applyTax(),
                r.taxRate(), r.taxAmount(), r.total(), r.separateFreight(), r.separatePackaging(), r.estimatedProfit(),
                r.estimatedMarginPercent(), r.custom(), r.costMethod(), r.priceMethod(), r.priceSource(), r.costKnown(), r.costItems(),
                r.costItemsCost(), r.logisticsCost(), r.logisticsMode(), r.suggestedPrice(), r.manualPrice(), r.estimatedMarkupPercent());
    }

    // =================================================================== reglas

    @Transactional(readOnly = true)
    public PageResponse<RuleDto> listRules(String q, Long productId, Boolean active, Long materialId, Integer page, Integer size, String sort) {
        var pageable = Pagination.of(page, size, sort, Set.of("name", "updatedAt"), "name,asc");
        var result = rules.search(Codes.like(q), productId, active, materialId, pageable);
        return PageResponse.of(result, toRuleDtos(result.getContent()));
    }

    @Transactional(readOnly = true)
    public RuleDto getRule(Long id) {
        return toRuleDtos(List.of(findRule(id))).get(0);
    }

    @Transactional
    public RuleDto createRule(RuleRequest req) {
        PricingRule r = new PricingRule();
        r.setCreatedBy(CurrentUser.id());
        applyRule(r, req);
        validateNoConflict(r);
        rules.save(r);
        audit.record("PRICING_RULE_CREATED", "PRICING_RULE", r.getId(), "Creó la regla de precio «" + r.getName() + "»",
                null, ruleSnapshot(r));
        return getRule(r.getId());
    }

    @Transactional
    public RuleDto updateRule(Long id, RuleRequest req) {
        PricingRule r = findRule(id);
        if (req.version() != null && !req.version().equals(r.getVersion())) {
            throw new org.springframework.orm.ObjectOptimisticLockingFailureException(PricingRule.class, id);
        }
        Map<String, Object> before = ruleSnapshot(r);
        applyRule(r, req);
        r.setUpdatedBy(CurrentUser.id());
        validateNoConflict(r);
        rules.save(r);
        audit.record("PRICING_RULE_UPDATED", "PRICING_RULE", id, "Modificó la regla de precio «" + r.getName() + "»",
                before, ruleSnapshot(r));
        return getRule(id);
    }

    private void applyRule(PricingRule r, RuleRequest req) {
        Material m = materials.findById(req.materialId()).orElseThrow(() -> ApiException.field("materialId", "Selecciona el material al que aplica."));
        if (req.productId() != null && !products.existsById(req.productId())) throw ApiException.field("productId", "El producto no existe.");
        if (!ACTIVE_RULE_TYPES.contains(req.ruleType())) throw ApiException.field("ruleType", "Ese tipo de regla ya no está disponible.");
        BaseType base = switch (req.ruleType()) {
            case PERCENTAGE -> {
                if (req.baseType() != BaseType.MATERIAL_UNIT_PRICE && req.baseType() != BaseType.REFERENCE_PRICE) {
                    throw ApiException.field("baseType", "Indica la base del porcentaje: el precio del material o un precio de referencia.");
                }
                if (req.value().compareTo(new BigDecimal("1000")) > 0) throw ApiException.field("value", "El porcentaje es demasiado alto.");
                yield req.baseType();
            }
            case PER_UNIT -> BaseType.CONSUMED_QUANTITY;
            default -> BaseType.NONE;
        };
        if (base == BaseType.REFERENCE_PRICE && !Money.isPositive(req.referencePrice())) {
            throw ApiException.field("referencePrice", "Indica el precio de referencia sobre el que se aplica el porcentaje.");
        }
        if (req.ruleType() == RuleType.UNIT_PRICE && req.value().signum() <= 0) {
            throw ApiException.field("value", "Indica el precio autorizado por unidad.");
        }
        r.setTargetType(TargetType.MATERIAL);
        r.setMaterialId(m.getId());
        r.setOptionId(null);
        r.setGradeId(null);
        r.setSizeId(null);
        r.setProductId(req.productId());
        r.setName(req.name().trim());
        r.setDescription(Codes.blankToNull(req.description()));
        r.setRuleType(req.ruleType());
        r.setBaseType(base);
        r.setComponentType(null);
        r.setValue(req.ruleType() == RuleType.NO_CHANGE ? BigDecimal.ZERO : req.value());
        r.setReferencePrice(base == BaseType.REFERENCE_PRICE ? req.referencePrice() : null);
        r.setUnitCode(req.ruleType() == RuleType.UNIT_PRICE || req.ruleType() == RuleType.PER_UNIT ? m.getUnitCode() : null);
        r.setStackable(false);
        r.setPriority(100);
        if (req.active() != null) r.setActive(req.active());
    }

    /** Una sola regla activa por material y alcance: evita calcular dos veces el mismo material. */
    private void validateNoConflict(PricingRule r) {
        if (!r.isActive()) return;
        for (PricingRule other : rules.findSameScope(r.getMaterialId(), r.getProductId())) {
            if (other.getId().equals(r.getId())) continue;
            throw ApiException.business("RULE_CONFLICT", "Ya existe la regla «" + other.getName()
                    + "» para el mismo material" + (r.getProductId() == null ? "" : " y producto")
                    + ". Edítala o desactívala: un material sólo puede tener una regla activa por alcance.");
        }
    }

    private PricingRule findRule(Long id) {
        return rules.findById(id).orElseThrow(() -> ApiException.notFound("La regla de precio"));
    }

    private List<RuleDto> toRuleDtos(List<PricingRule> list) {
        boolean costs = CurrentUser.has(Perms.COSTS_VIEW) || CurrentUser.has(Perms.PRICING_MANAGE);
        Map<Long, Material> mats = materials.findAllById(list.stream().map(PricingRule::getMaterialId).filter(Objects::nonNull).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Material::getId, Function.identity()));
        Map<Long, String> typeNames = types.findAll().stream().collect(Collectors.toMap(MaterialType::getId, MaterialType::getName));
        Map<Long, Product> prods = products.findAllById(list.stream().map(PricingRule::getProductId).filter(Objects::nonNull).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Product::getId, Function.identity()));
        return list.stream().map(r -> {
            Material m = r.getMaterialId() == null ? null : mats.get(r.getMaterialId());
            Product p = r.getProductId() == null ? null : prods.get(r.getProductId());
            boolean legacy = r.getTargetType() != TargetType.MATERIAL || !ACTIVE_RULE_TYPES.contains(r.getRuleType())
                    || r.getBaseType() == BaseType.BASE_COST || r.getBaseType() == BaseType.COMPONENT || r.getSizeId() != null;
            return new RuleDto(r.getId(), r.getName(), r.getDescription(), r.getTargetType(), r.getMaterialId(),
                    m == null ? null : m.getName(), m == null ? null : typeNames.get(m.getMaterialTypeId()), m == null ? null : m.getUnitCode(),
                    m == null || !costs ? null : m.getUnitPrice(), r.getProductId(), p == null ? null : p.getBaseCode(), r.getRuleType(),
                    r.getBaseType(), r.getValue(), r.getReferencePrice(), r.getUnitCode(), r.isActive(), legacy, summary(r, m),
                    r.getUpdatedAt(), r.getVersion());
        }).toList();
    }

    /** Descripción en lenguaje sencillo de la regla. */
    static String summary(PricingRule r, Material m) {
        String v = r.getValue() == null ? "0" : r.getValue().stripTrailingZeros().toPlainString();
        String unit = m == null ? "unidad" : unitName(m.getUnitCode());
        return switch (r.getRuleType()) {
            case UNIT_PRICE -> "Precio autorizado de $" + v + " por " + unit + " (sustituye el precio del material)";
            case PERCENTAGE -> r.getBaseType() == BaseType.REFERENCE_PRICE
                    ? "+" + v + "% sobre el precio de referencia de $" + Money.money(r.getReferencePrice()).toPlainString() + " por " + unit
                    : r.getBaseType() == BaseType.MATERIAL_UNIT_PRICE ? "+" + v + "% sobre el precio del material"
                    : "Regla histórica: +" + v + "% sobre el costo base (desactivada)";
            case FIXED_AMOUNT -> "+$" + v + " fijo por producto";
            case PER_UNIT -> "+$" + v + " por cada " + unit;
            case NO_CHANGE -> "Sin incremento: el precio del material es el costo final";
            default -> "Regla histórica (desactivada)";
        };
    }

    static String unitName(String code) {
        if (code == null) return "unidad";
        return switch (code) {
            case "PZA" -> "pieza";
            case "ML" -> "metro lineal";
            case "M2" -> "metro cuadrado";
            case "JGO" -> "juego";
            case "SRV" -> "servicio";
            default -> "unidad";
        };
    }

    private static Map<String, Object> ruleSnapshot(PricingRule r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", r.getName());
        m.put("materialId", r.getMaterialId());
        m.put("productId", r.getProductId());
        m.put("ruleType", r.getRuleType());
        m.put("baseType", r.getBaseType());
        m.put("value", r.getValue());
        m.put("referencePrice", r.getReferencePrice());
        m.put("active", r.isActive());
        return m;
    }
}
