package com.barbaro.api.pricing;

import com.barbaro.api.attributes.Attribute;
import com.barbaro.api.attributes.AttributeOption;
import com.barbaro.api.attributes.AttributeOptionRepository;
import com.barbaro.api.attributes.AttributeRepository;
import com.barbaro.api.audit.AuditService;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.Codes;
import com.barbaro.api.common.PageResponse;
import com.barbaro.api.common.Pagination;
import com.barbaro.api.materials.*;
import com.barbaro.api.products.Product;
import com.barbaro.api.products.ProductRepository;
import com.barbaro.api.products.ProductSize;
import com.barbaro.api.products.ProductSizeRepository;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.barbaro.api.pricing.PricingDtos.*;
import static com.barbaro.api.pricing.PricingModel.*;

@Service
public class PricingService {
    private final PricingEngine engine;
    private final ConfigurationLoader loader;
    private final PricingRuleRepository rules;
    private final PricingOverrideRepository overrides;
    private final AttributeOptionRepository options;
    private final AttributeRepository attributes;
    private final MaterialRepository materials;
    private final MaterialGradeRepository grades;
    private final MaterialTypeRepository types;
    private final ProductRepository products;
    private final ProductSizeRepository sizes;
    private final AuditService audit;

    public PricingService(PricingEngine engine, ConfigurationLoader loader, PricingRuleRepository rules,
                          PricingOverrideRepository overrides, AttributeOptionRepository options, AttributeRepository attributes,
                          MaterialRepository materials, MaterialGradeRepository grades, MaterialTypeRepository types,
                          ProductRepository products, ProductSizeRepository sizes, AuditService audit) {
        this.engine = engine;
        this.loader = loader;
        this.rules = rules;
        this.overrides = overrides;
        this.options = options;
        this.attributes = attributes;
        this.materials = materials;
        this.grades = grades;
        this.types = types;
        this.products = products;
        this.sizes = sizes;
        this.audit = audit;
    }

    // =================================================================== cálculo

    public record Calculation(ConfigurationLoader.Loaded loaded, PricingResult result) {}

    @Transactional(readOnly = true)
    public Calculation compute(CalculateRequest req) {
        ConfigurationLoader.Loaded loaded = loader.load(toLoaderRequest(req));
        return new Calculation(loaded, engine.calculate(loaded.input()));
    }

    @Transactional(readOnly = true)
    public PricingResponse calculate(CalculateRequest req) {
        if (req.discountValue() != null && req.discountValue().signum() > 0) CurrentUser.require(Perms.QUOTATIONS_DISCOUNT);
        Calculation c = compute(req);
        return toResponse(c.loaded(), c.result());
    }

    public static ConfigurationLoader.Request toLoaderRequest(CalculateRequest req) {
        List<ConfigurationLoader.Selection> sels = req.selections() == null ? List.of() :
                req.selections().stream().map(s -> new ConfigurationLoader.Selection(s.attributeId(), s.optionId())).toList();
        return new ConfigurationLoader.Request(req.productId(), req.sizeId(), sels, req.quantity() == null ? 1 : req.quantity(),
                req.discountType(), req.discountValue());
    }

    /** Respuesta filtrada por permisos: sin COSTS_VIEW no se entregan costos ni pasos internos. */
    public static PricingResponse toResponse(ConfigurationLoader.Loaded l, PricingResult r) {
        boolean costs = CurrentUser.has(Perms.COSTS_VIEW);
        boolean profits = CurrentUser.has(Perms.PROFITS_VIEW);
        List<Step> steps = r.steps().stream().filter(s -> costs || !"COST".equals(s.kind())).toList();
        CostDetail cost = costs ? new CostDetail(r.pricingMode(), r.baseCost(), r.substitutions(), r.increments(), r.manufacturingCost(),
                r.packagingCost(), r.packagingMode(), r.freightCost(), r.freightMode(), r.costForPrice(), r.totalCost(),
                r.markupStrategy(), r.markupPercent(), profits ? r.estimatedProfit() : null, profits ? r.estimatedMarginPercent() : null) : null;
        List<SelectedOptionDto> sel = l.selected().stream()
                .map(s -> new SelectedOptionDto(s.attributeId(), s.attributeName(), s.optionId(), s.optionCode(), s.optionName())).toList();
        return new PricingResponse(r.valid(), r.errors(), r.warnings(), l.product().getId(), l.product().getName(),
                l.product().getBaseCode(), l.configCode(), l.size() == null ? null : l.size().getId(),
                l.size() == null ? null : l.size().getName(), sel, r.unitPrice(), r.quantity(), r.grossAmount(), r.discountAmount(),
                r.netAmount(), r.taxRate(), r.taxAmount(), r.total(), r.separateFreight(), r.separatePackaging(), steps, cost);
    }

    // =================================================================== reglas

    @Transactional(readOnly = true)
    public PageResponse<RuleDto> listRules(String q, TargetType targetType, Long productId, Boolean active, Long optionId,
                                           Long materialId, Long gradeId, Integer page, Integer size, String sort) {
        var pageable = Pagination.of(page, size, sort, Set.of("name", "priority", "updatedAt"), "name,asc");
        var result = rules.search(Codes.like(q), targetType, productId, active, optionId, materialId, gradeId, pageable);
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
        // ---- objetivo
        r.setTargetType(req.targetType());
        r.setOptionId(null);
        r.setMaterialId(null);
        r.setGradeId(null);
        switch (req.targetType()) {
            case OPTION -> {
                if (req.optionId() == null || !options.existsById(req.optionId())) throw ApiException.field("optionId", "Selecciona la opción a la que aplica.");
                r.setOptionId(req.optionId());
            }
            case MATERIAL -> {
                if (req.materialId() == null || !materials.existsById(req.materialId())) throw ApiException.field("materialId", "Selecciona el material al que aplica.");
                r.setMaterialId(req.materialId());
            }
            case GRADE -> {
                if (req.gradeId() == null || !grades.existsById(req.gradeId())) throw ApiException.field("gradeId", "Selecciona el rango comercial al que aplica.");
                r.setGradeId(req.gradeId());
            }
        }
        // ---- alcance
        if (req.sizeId() != null && req.productId() == null) throw ApiException.field("sizeId", "Para limitar a un tamaño, selecciona también el producto.");
        if (req.productId() != null && !products.existsById(req.productId())) throw ApiException.field("productId", "El producto no existe.");
        if (req.sizeId() != null) {
            ProductSize s = sizes.findById(req.sizeId()).orElseThrow(() -> ApiException.field("sizeId", "El tamaño no existe."));
            if (!s.getProductId().equals(req.productId())) throw ApiException.field("sizeId", "El tamaño no pertenece al producto seleccionado.");
        }
        r.setProductId(req.productId());
        r.setSizeId(req.sizeId());

        // ---- tipo y base (combinaciones válidas explícitas)
        BaseType base = switch (req.ruleType()) {
            case PERCENTAGE -> {
                BaseType b = req.baseType() == null ? BaseType.BASE_COST : req.baseType();
                if (b != BaseType.BASE_COST && b != BaseType.COMPONENT) {
                    throw ApiException.field("baseType", "Un incremento porcentual se aplica sobre el costo base o sobre un componente.");
                }
                yield b;
            }
            case REPLACE_COMPONENT -> BaseType.COMPONENT;
            case PER_UNIT -> BaseType.CONSUMED_QUANTITY;
            case PERCENT_OF_UNIT_PRICE -> BaseType.MATERIAL_UNIT_PRICE;
            case FIXED_AMOUNT, MATERIAL_SUBSTITUTION, NO_CHANGE -> BaseType.NONE;
        };
        if (base == BaseType.COMPONENT && req.componentType() == null) {
            throw ApiException.field("componentType", "Selecciona el componente del costo (ej. Madera).");
        }
        if (req.ruleType() == RuleType.PERCENTAGE && req.value().compareTo(new BigDecimal("1000")) > 0) {
            throw ApiException.field("value", "El porcentaje es demasiado alto.");
        }
        if (req.ruleType() == RuleType.PERCENT_OF_UNIT_PRICE && req.value().compareTo(new BigDecimal("1000")) > 0) {
            throw ApiException.field("value", "El porcentaje es demasiado alto.");
        }
        if (req.ruleType() == RuleType.MATERIAL_SUBSTITUTION) {
            boolean ok = req.targetType() == TargetType.MATERIAL
                    || (req.targetType() == TargetType.OPTION && options.findById(req.optionId()).map(o -> o.getMaterialId() != null).orElse(false));
            if (!ok) throw ApiException.field("targetType", "La sustitución de material requiere un material concreto (o una opción vinculada a un material).");
        }
        r.setName(req.name().trim());
        r.setDescription(Codes.blankToNull(req.description()));
        r.setRuleType(req.ruleType());
        r.setBaseType(base);
        r.setComponentType(base == BaseType.COMPONENT ? req.componentType() : null);
        r.setValue(req.ruleType() == RuleType.NO_CHANGE || req.ruleType() == RuleType.MATERIAL_SUBSTITUTION ? BigDecimal.ZERO : req.value());
        r.setUnitCode(req.ruleType() == RuleType.PER_UNIT ? Codes.blankToNull(req.unitCode()) : null);
        r.setPriority(req.priority() == null ? 100 : req.priority());
        r.setStackable(Boolean.TRUE.equals(req.stackable()));
        if (req.active() != null) r.setActive(req.active());
    }

    /** Impide guardar reglas ambiguas: mismo objetivo + mismo alcance y alguna no acumulable. */
    private void validateNoConflict(PricingRule r) {
        if (!r.isActive()) return;
        for (PricingRule other : rules.findSameScope(r.getTargetType(), r.targetId(), r.getProductId(), r.getSizeId())) {
            if (other.getId().equals(r.getId())) continue;
            if (!other.isStackable() || !r.isStackable()) {
                throw ApiException.business("RULE_CONFLICT", "Ya existe la regla «" + other.getName()
                        + "» para el mismo elemento y alcance. Desactívala, edítala, o marca ambas como acumulables si deben sumarse.");
            }
        }
    }

    // =================================================================== precios especiales

    @Transactional(readOnly = true)
    public List<OverrideDto> listOverrides(Long productId) {
        boolean costs = CurrentUser.has(Perms.COSTS_VIEW);
        return overrides.findByProductIdOrderByCreatedAtDesc(productId).stream()
                .filter(o -> costs || o.getPriceType() == PricingOverride.PriceType.SALE_PRICE)
                .map(PricingService::toOverrideDto).toList();
    }

    @Transactional
    public OverrideDto createOverride(Long productId, OverrideRequest req) {
        if (!productId.equals(req.configuration().productId())) throw ApiException.field("configuration", "La configuración no corresponde al producto.");
        ConfigurationLoader.Loaded l = loader.load(toLoaderRequest(req.configuration()));
        overrides.findByProductIdAndConfigKeyAndPriceTypeAndActiveTrue(productId, l.configKey(), req.priceType()).ifPresent(existing -> {
            existing.setActive(false);
            overrides.saveAndFlush(existing);
        });
        PricingOverride o = new PricingOverride();
        o.setProductId(productId);
        o.setConfigKey(l.configKey());
        o.setConfigCode(l.configCode());
        o.setPriceType(req.priceType());
        o.setAmount(req.amount());
        o.setReason(req.reason().trim());
        o.setCreatedBy(CurrentUser.id());
        overrides.save(o);
        audit.record("PRICING_OVERRIDE_CREATED", "PRODUCT", productId, "Definió un precio especial para " + l.configCode(),
                null, Map.of("type", req.priceType(), "amount", req.amount()));
        return toOverrideDto(o);
    }

    @Transactional
    public void deactivateOverride(Long productId, Long overrideId) {
        PricingOverride o = overrides.findById(overrideId).filter(x -> x.getProductId().equals(productId))
                .orElseThrow(() -> ApiException.notFound("El precio especial"));
        o.setActive(false);
        overrides.save(o);
        audit.record("PRICING_OVERRIDE_DISABLED", "PRODUCT", productId, "Desactivó el precio especial de " + o.getConfigCode());
    }

    // =================================================================== apoyo

    private PricingRule findRule(Long id) {
        return rules.findById(id).orElseThrow(() -> ApiException.notFound("La regla de precio"));
    }

    private List<RuleDto> toRuleDtos(List<PricingRule> list) {
        Map<Long, AttributeOption> opts = options.findAllById(ids(list, PricingRule::getOptionId)).stream()
                .collect(Collectors.toMap(AttributeOption::getId, Function.identity()));
        Map<Long, Attribute> attrs = attributes.findAllById(opts.values().stream().map(AttributeOption::getAttributeId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Attribute::getId, Function.identity()));
        Map<Long, Material> mats = materials.findAllById(ids(list, PricingRule::getMaterialId)).stream()
                .collect(Collectors.toMap(Material::getId, Function.identity()));
        Map<Long, MaterialGrade> grs = grades.findAllById(ids(list, PricingRule::getGradeId)).stream()
                .collect(Collectors.toMap(MaterialGrade::getId, Function.identity()));
        Map<Long, String> typeNames = types.findAll().stream().collect(Collectors.toMap(MaterialType::getId, MaterialType::getName));
        Map<Long, Product> prods = products.findAllById(ids(list, PricingRule::getProductId)).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        Map<Long, ProductSize> szs = sizes.findAllById(ids(list, PricingRule::getSizeId)).stream()
                .collect(Collectors.toMap(ProductSize::getId, Function.identity()));
        return list.stream().map(r -> {
            String targetName = null, group = null;
            switch (r.getTargetType()) {
                case OPTION -> {
                    AttributeOption o = opts.get(r.getOptionId());
                    targetName = o == null ? null : o.getName();
                    group = o == null ? null : Optional.ofNullable(attrs.get(o.getAttributeId())).map(Attribute::getName).orElse(null);
                }
                case MATERIAL -> {
                    Material m = mats.get(r.getMaterialId());
                    targetName = m == null ? null : m.getName();
                    group = m == null ? null : typeNames.get(m.getMaterialTypeId());
                }
                case GRADE -> {
                    MaterialGrade g = grs.get(r.getGradeId());
                    targetName = g == null ? null : g.getName();
                    group = g == null ? null : "Rango de " + typeNames.getOrDefault(g.getMaterialTypeId(), "material");
                }
            }
            Product p = r.getProductId() == null ? null : prods.get(r.getProductId());
            ProductSize s = r.getSizeId() == null ? null : szs.get(r.getSizeId());
            return new RuleDto(r.getId(), r.getName(), r.getDescription(), r.getTargetType(), r.getOptionId(), r.getMaterialId(),
                    r.getGradeId(), targetName, group, r.getProductId(), p == null ? null : p.getBaseCode() + " — " + p.getName(),
                    r.getSizeId(), s == null ? null : s.getName(), r.getRuleType(), r.getBaseType(), r.getComponentType(),
                    r.getValue(), r.getUnitCode(), r.getPriority(), r.isStackable(), r.isActive(), summary(r), r.getUpdatedAt(), r.getVersion());
        }).toList();
    }

    /** Descripción en lenguaje sencillo de la regla. */
    static String summary(PricingRule r) {
        String v = r.getValue() == null ? "0" : r.getValue().stripTrailingZeros().toPlainString();
        return switch (r.getRuleType()) {
            case PERCENTAGE -> "+" + v + "% sobre " + (r.getBaseType() == BaseType.COMPONENT
                    ? "el componente " + PricingEngine.componentName(r.getComponentType()).toLowerCase(Locale.ROOT) : "el costo base");
            case FIXED_AMOUNT -> "+$" + v + " fijo";
            case PER_UNIT -> "+$" + v + " por cada unidad consumida" + (r.getUnitCode() != null ? " (" + r.getUnitCode() + ")" : "");
            case PERCENT_OF_UNIT_PRICE -> "+" + v + "% sobre el precio por unidad del material de referencia × consumo";
            case MATERIAL_SUBSTITUTION -> "Sustituye el costo del material (diferencia si el estándar está incluido)";
            case REPLACE_COMPONENT -> "Reemplaza el componente " + PricingEngine.componentName(r.getComponentType()).toLowerCase(Locale.ROOT) + " por $" + v;
            case NO_CHANGE -> "Sin incremento";
        };
    }

    private static Set<Long> ids(List<PricingRule> list, Function<PricingRule, Long> f) {
        return list.stream().map(f).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    private static Map<String, Object> ruleSnapshot(PricingRule r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", r.getName());
        m.put("targetType", r.getTargetType());
        m.put("targetId", r.targetId());
        m.put("productId", r.getProductId());
        m.put("sizeId", r.getSizeId());
        m.put("ruleType", r.getRuleType());
        m.put("baseType", r.getBaseType());
        m.put("componentType", r.getComponentType());
        m.put("value", r.getValue());
        m.put("stackable", r.isStackable());
        m.put("active", r.isActive());
        return m;
    }

    private static OverrideDto toOverrideDto(PricingOverride o) {
        return new OverrideDto(o.getId(), o.getProductId(), o.getConfigCode(), o.getPriceType().name(), o.getAmount(), o.getReason(),
                o.isActive(), o.getCreatedAt());
    }
}
