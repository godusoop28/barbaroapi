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
import com.barbaro.api.products.ProductMaterial;
import com.barbaro.api.products.ProductMaterialRepository;
import com.barbaro.api.products.ProductRepository;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import com.barbaro.api.settings.CompanySettings;
import com.barbaro.api.settings.SettingsService;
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

    public PricingService(PricingEngine engine, PricingRuleRepository rules, MaterialRepository materials, MaterialTypeRepository types,
                          ProductRepository products, ProductMaterialRepository composition, CategoryRepository categories,
                          SettingsService settings, AuditService audit) {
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

    /** baseline: cálculo a medidas originales (sólo cuando se solicitaron medidas personalizadas). */
    public record Calculation(Product product, Category category, List<ProductMaterial> composition, PricingResult result,
                              PricingResult baseline) {}

    @Transactional(readOnly = true)
    public Calculation compute(CalculateRequest req) {
        Product p = products.findById(req.productId()).orElseThrow(() -> ApiException.notFound("El producto"));
        List<ProductMaterial> comp = composition.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        CompanySettings s = settings.entity();
        boolean applyTax = req.applyTax() == null || req.applyTax();
        int qty = req.quantity() == null ? 1 : req.quantity();
        List<MaterialLine> lines = lines(p.getId(), comp);
        CustomRequest custom = req.customDimensions() == null ? null : req.customDimensions().toModel();
        PricingResult result = engine.calculate(new PricingInput(productData(p), lines, custom, strategy(s.getMarkupStrategy()),
                s.getMarkupPercent(), applyTax, s.getTaxRate(), qty, req.discountType(), req.discountValue()));
        PricingResult baseline = custom == null ? null : engine.calculate(new PricingInput(productData(p), lines, null,
                strategy(s.getMarkupStrategy()), s.getMarkupPercent(), applyTax, s.getTaxRate(), 1, null, null));
        if (!p.isActive()) {
            List<Issue> errs = new ArrayList<>(result.errors());
            errs.add(0, new Issue("PRODUCT_INACTIVE", "El producto " + p.getBaseCode() + " está inactivo.", null));
            result = withErrors(result, errs);
        }
        return new Calculation(p, categories.findById(p.getCategoryId()).orElse(null), comp, result, baseline);
    }

    /** Resumen a medidas originales (ficha de producto, listados). */
    @Transactional(readOnly = true)
    public PricingResult summary(Product p, List<ProductMaterial> comp) {
        CompanySettings s = settings.entity();
        return engine.calculate(new PricingInput(productData(p), lines(p.getId(), comp), null, strategy(s.getMarkupStrategy()),
                s.getMarkupPercent(), false, s.getTaxRate(), 1, null, null));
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
                r.freightCost(), r.freightMode(), r.costForPrice(), r.totalCost(), r.markupStrategy(), r.markupPercent(),
                profits ? r.estimatedProfit() : null, profits ? r.estimatedMarginPercent() : null, r.materials(),
                cr != null ? cr.source() : (p.isCustomDimensionsEnabled() ? p.getReferenceCostSource() : ReferenceSource.MATERIALS),
                cr == null ? null : Money.money(cr.referenceCost()), cr == null ? null : Money.money(cr.adjustedCost()),
                cr == null ? null : Money.money(cr.difference())) : null;
        BigDecimal original = c.baseline() == null ? null : (c.baseline().valid() ? c.baseline().unitPrice() : null);
        BigDecimal diff = original == null || !r.valid() ? null : r.unitPrice().subtract(original);
        return new PricingResponse(r.valid(), r.errors(), r.warnings(), p.getId(), p.getBaseCode(),
                c.category() == null ? null : c.category().getName(), Dimensions.of(p), Dimensions.manufacturingTime(p),
                customDto(cr), original, r.unitPrice(), diff, r.quantity(), r.grossAmount(), r.discountAmount(), r.netAmount(),
                r.applyTax(), r.taxRate(), r.taxAmount(), r.total(), r.separateFreight(), r.separatePackaging(), steps, cost,
                cr == null ? null : ESTIMATE_NOTICE);
    }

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
        int i = 0;
        for (CompositionItem it : req.materials()) {
            if (!seen.add(it.materialId())) throw ApiException.field("materials", "Un material está repetido.");
            Material m = materials.findById(it.materialId()).orElseThrow(() -> ApiException.field("materials", "Un material no existe."));
            ProductMaterial pm = new ProductMaterial();
            pm.setMaterialId(m.getId());
            CostBasis basis = it.costBasis() != null ? it.costBasis()
                    : types.findById(m.getMaterialTypeId()).map(MaterialType::getCostBasis).orElse(CostBasis.PER_UNIT);
            pm.setCostBasis(basis);
            pm.setQuantity(basis == CostBasis.PER_PRODUCT ? null : it.quantity());
            pm.setProductCost(basis == CostBasis.PER_PRODUCT ? it.productCost() : null);
            pm.setUnitCode(m.getUnitCode());
            pm.setScaling(it.scaling() == null ? Scaling.LINEAR : it.scaling());
            pm.setSortOrder(i++);
            comp.add(pm);
        }
        CompanySettings s = settings.entity();
        ProductData pd = new ProductData(req.productId(), "el producto", req.markupStrategy(), req.markupStrategy() == null ? null : req.markupPercent(),
                Money.nz(req.packagingCost()), req.packagingMode() == null ? ChargeMode.IN_COST : req.packagingMode(),
                Money.nz(req.freightCost()), req.freightMode() == null ? ChargeMode.IN_COST : req.freightMode(), "cm", null, null);
        PricingResult r = engine.calculate(new PricingInput(pd, lines(req.productId(), comp), null, strategy(s.getMarkupStrategy()),
                s.getMarkupPercent(), false, s.getTaxRate(), 1, null, null));
        List<Issue> errs = r.errors().stream().filter(e -> !"NO_COMPOSITION".equals(e.code())).toList();
        return new CompositionPreview(errs.isEmpty() && !comp.isEmpty(), errs, r.materials(), comp.size(), r.materialsCost(),
                r.manufacturingCost(), r.totalCost(), r.markupStrategy(), r.markupPercent(), r.valid() ? r.unitPrice() : null);
    }

    // =================================================================== carga

    public static ProductData productData(Product p) {
        return new ProductData(p.getId(), p.getBaseCode(), strategy(p.getMarkupStrategy()), p.getMarkupPercent(),
                Money.nz(p.getPackagingCost()), ChargeMode.valueOf(p.getPackagingMode().name()),
                Money.nz(p.getFreightCost()), ChargeMode.valueOf(p.getFreightMode().name()), p.getDimensionUnit(),
                new Dims(p.getLength(), p.getWidth(), p.getHeight(), p.getDiameter()),
                new CustomConfig(p.isCustomDimensionsEnabled(), p.getReferenceDimension(), p.getAdjustmentMethod(),
                        p.getReferenceCostSource(), p.getSupplierReferenceCost(), p.getCustomMinMeasure(), p.getCustomMaxMeasure()));
    }

    /** Líneas del motor: material + regla aplicable (la del producto tiene prioridad sobre la global). */
    public List<MaterialLine> lines(Long productId, List<ProductMaterial> comp) {
        if (comp.isEmpty()) return List.of();
        Set<Long> ids = comp.stream().map(ProductMaterial::getMaterialId).collect(Collectors.toSet());
        Map<Long, Material> mats = materials.findAllById(ids).stream().collect(Collectors.toMap(Material::getId, Function.identity()));
        Map<Long, String> typeNames = types.findAllById(mats.values().stream().map(Material::getMaterialTypeId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(MaterialType::getId, MaterialType::getName));
        Map<Long, PricingRule> ruleByMaterial = new HashMap<>();
        for (PricingRule r : rules.findForMaterials(productId == null ? -1L : productId, ids)) {
            PricingRule current = ruleByMaterial.get(r.getMaterialId());
            if (current == null || (current.getProductId() == null && r.getProductId() != null)) ruleByMaterial.put(r.getMaterialId(), r);
        }
        List<MaterialLine> out = new ArrayList<>();
        for (ProductMaterial pm : comp) {
            Material m = mats.get(pm.getMaterialId());
            if (m == null) continue;
            PricingRule r = ruleByMaterial.get(m.getId());
            out.add(new MaterialLine(m.getId(), m.getName(), typeNames.get(m.getMaterialTypeId()), pm.getUnitCode(), m.getUnitCode(),
                    pm.getQuantity(), pm.getScaling(), m.getUnitPrice(), m.isActive(), r == null ? null : r.toData(),
                    pm.getCostBasis(), pm.getProductCost()));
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
                r.estimatedMarginPercent(), r.custom());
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
