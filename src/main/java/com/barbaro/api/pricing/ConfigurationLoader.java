package com.barbaro.api.pricing;

import com.barbaro.api.attributes.Attribute;
import com.barbaro.api.attributes.AttributeOption;
import com.barbaro.api.attributes.AttributeOptionRepository;
import com.barbaro.api.attributes.AttributeRepository;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.materials.Material;
import com.barbaro.api.materials.MaterialRepository;
import com.barbaro.api.products.*;
import com.barbaro.api.settings.CompanySettings;
import com.barbaro.api.settings.SettingsService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.barbaro.api.pricing.PricingModel.*;

/**
 * Carga desde PostgreSQL todo lo necesario para calcular una configuración y valida la selección:
 * tamaño, características obligatorias, opciones permitidas/activas, combinaciones restringidas.
 * Genera también el código de configuración (determinista) y la llave normalizada.
 */
@Service
public class ConfigurationLoader {

    private final ProductRepository products;
    private final ProductSizeRepository sizes;
    private final ProductComponentRepository components;
    private final ProductAttributeRepository productAttributes;
    private final MaterialConsumptionRepository consumptions;
    private final VariantConstraintRepository constraints;
    private final AttributeRepository attributes;
    private final AttributeOptionRepository options;
    private final MaterialRepository materials;
    private final PricingRuleRepository rules;
    private final PricingOverrideRepository overrides;
    private final SettingsService settings;

    public record Selection(Long attributeId, Long optionId) {}

    public record Request(Long productId, Long sizeId, List<Selection> selections, int quantity,
                          DiscountType discountType, BigDecimal discountValue) {}

    public record SelectedOption(Long attributeId, String attributeName, Long optionId, String optionCode, String optionName,
                                 int sortOrder) {}

    public record Loaded(Product product, ProductSize size, List<SelectedOption> selected, String configKey, String configCode,
                         PricingInput input, BigDecimal taxRate) {}

    public ConfigurationLoader(ProductRepository products, ProductSizeRepository sizes, ProductComponentRepository components,
                               ProductAttributeRepository productAttributes, MaterialConsumptionRepository consumptions,
                               VariantConstraintRepository constraints, AttributeRepository attributes,
                               AttributeOptionRepository options, MaterialRepository materials, PricingRuleRepository rules,
                               PricingOverrideRepository overrides, SettingsService settings) {
        this.products = products;
        this.sizes = sizes;
        this.components = components;
        this.productAttributes = productAttributes;
        this.consumptions = consumptions;
        this.constraints = constraints;
        this.attributes = attributes;
        this.options = options;
        this.materials = materials;
        this.rules = rules;
        this.overrides = overrides;
        this.settings = settings;
    }

    @Transactional(readOnly = true)
    public Loaded load(Request req) {
        Product product = products.findById(req.productId()).orElseThrow(() -> ApiException.notFound("El producto"));
        List<Issue> pre = new ArrayList<>();
        if (!product.isActive()) pre.add(new Issue("INACTIVE_PRODUCT", "El producto está desactivado.", null));
        if (req.quantity() < 1) throw ApiException.field("quantity", "La cantidad debe ser al menos 1.");
        if (req.quantity() > 10000) throw ApiException.field("quantity", "La cantidad es demasiado grande.");

        // ---- tamaño
        List<ProductSize> productSizes = sizes.findByProductIdOrderBySortOrderAscIdAsc(product.getId());
        List<ProductSize> activeSizes = productSizes.stream().filter(ProductSize::isActive).toList();
        ProductSize size = null;
        if (req.sizeId() != null) {
            size = productSizes.stream().filter(s -> s.getId().equals(req.sizeId())).findFirst()
                    .orElseThrow(() -> ApiException.field("sizeId", "El tamaño no pertenece a este producto."));
            if (!size.isActive()) pre.add(new Issue("INACTIVE_SIZE", "El tamaño " + size.getName() + " ya no está disponible.", null));
        } else if (!activeSizes.isEmpty()) {
            pre.add(new Issue("SIZE_REQUIRED", "Selecciona un tamaño.", null));
        }

        // ---- características
        List<ProductAttribute> pas = productAttributes.findByProductIdOrderBySortOrderAscIdAsc(product.getId());
        Map<Long, Attribute> attrById = attributes.findAllById(pas.stream().map(ProductAttribute::getAttributeId).toList())
                .stream().collect(Collectors.toMap(Attribute::getId, Function.identity()));
        Map<Long, Long> requested = new HashMap<>();
        for (Selection s : req.selections() == null ? List.<Selection>of() : req.selections()) {
            if (s.attributeId() == null) continue;
            if (s.optionId() != null) requested.put(s.attributeId(), s.optionId());
        }
        Set<Long> productAttrIds = pas.stream().map(ProductAttribute::getAttributeId).collect(Collectors.toSet());
        for (Long attrId : requested.keySet()) {
            if (!productAttrIds.contains(attrId)) throw ApiException.field("selections", "Se eligió una característica que no aplica a este producto.");
        }

        Map<Long, Long> chosen = new LinkedHashMap<>(); // attributeId -> optionId (en orden del producto)
        for (ProductAttribute pa : pas) {
            Attribute a = attrById.get(pa.getAttributeId());
            if (a == null || !a.isActive()) continue;
            Long opt = requested.containsKey(pa.getAttributeId()) ? requested.get(pa.getAttributeId()) : pa.getDefaultOptionId();
            if (opt == null) {
                if (pa.isRequired()) pre.add(new Issue("ATTRIBUTE_REQUIRED", "Selecciona " + a.getName().toLowerCase(Locale.ROOT) + ".", a.getId()));
                continue;
            }
            Optional<ProductAttribute.AllowedOption> allowed = pa.getOptions().stream().filter(o -> o.getOptionId().equals(opt)).findFirst();
            if (allowed.isEmpty()) throw ApiException.field("selections", "La opción elegida para " + a.getName() + " no está permitida en este producto.");
            if (!allowed.get().isActive()) pre.add(new Issue("INACTIVE_OPTION", "La opción elegida para " + a.getName() + " ya no está disponible.", a.getId()));
            chosen.put(a.getId(), opt);
        }

        Map<Long, AttributeOption> optById = options.findAllById(chosen.values()).stream()
                .collect(Collectors.toMap(AttributeOption::getId, Function.identity()));
        for (AttributeOption o : optById.values()) {
            if (!o.isActive()) pre.add(new Issue("INACTIVE_OPTION", "La opción " + o.getName() + " está desactivada.", o.getAttributeId()));
        }

        // ---- consumos (específico del tamaño o general del producto)
        List<MaterialConsumption> allCons = consumptions.findByProductId(product.getId());
        Map<Long, MaterialConsumption> consByAttr = new HashMap<>();
        for (MaterialConsumption c : allCons) {
            if (c.getSizeId() == null) consByAttr.putIfAbsent(c.getAttributeId(), c);
        }
        if (size != null) {
            for (MaterialConsumption c : allCons) {
                if (size.getId().equals(c.getSizeId())) consByAttr.put(c.getAttributeId(), c);
            }
        }
        Set<Long> standardIds = consByAttr.values().stream().map(MaterialConsumption::getStandardOptionId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, AttributeOption> stdOpts = options.findAllById(standardIds).stream().collect(Collectors.toMap(AttributeOption::getId, Function.identity()));

        Set<Long> materialIds = new HashSet<>();
        optById.values().forEach(o -> { if (o.getMaterialId() != null) materialIds.add(o.getMaterialId()); });
        stdOpts.values().forEach(o -> { if (o.getMaterialId() != null) materialIds.add(o.getMaterialId()); });
        Map<Long, Material> matById = materials.findAllById(materialIds).stream().collect(Collectors.toMap(Material::getId, Function.identity()));
        for (Long optId : chosen.values()) {
            AttributeOption o = optById.get(optId);
            if (o != null && o.getMaterialId() != null) {
                Material m = matById.get(o.getMaterialId());
                if (m != null && !m.isActive()) pre.add(new Issue("INACTIVE_MATERIAL", "El material " + m.getName() + " está desactivado.", o.getAttributeId()));
            }
        }

        // ---- restricciones de combinaciones
        Set<Long> chosenOpts = new HashSet<>(chosen.values());
        for (VariantConstraint vc : constraints.findByProductId(product.getId())) {
            if (!chosenOpts.contains(vc.getOptionAId())) continue;
            boolean hitOption = vc.getOptionBId() != null && chosenOpts.contains(vc.getOptionBId());
            boolean hitSize = vc.getSizeId() != null && size != null && vc.getSizeId().equals(size.getId());
            if ((vc.getOptionBId() == null || hitOption) && (vc.getSizeId() == null || hitSize) && (hitOption || hitSize)) {
                pre.add(new Issue("INCOMPATIBLE", "Combinación no permitida: " + vc.getReason(), null));
            }
        }

        // ---- selecciones para el motor
        List<AttributeSelection> sels = new ArrayList<>();
        List<SelectedOption> selected = new ArrayList<>();
        Map<Long, Integer> attrOrder = new HashMap<>();
        for (ProductAttribute pa : pas) attrOrder.put(pa.getAttributeId(), pa.getSortOrder());
        for (Map.Entry<Long, Long> e : chosen.entrySet()) {
            Attribute a = attrById.get(e.getKey());
            AttributeOption o = optById.get(e.getValue());
            if (o == null) continue;
            MaterialConsumption c = consByAttr.get(a.getId());
            ConsumptionData cd = null;
            if (c != null) {
                AttributeOption std = c.getStandardOptionId() == null ? null : stdOpts.get(c.getStandardOptionId());
                cd = new ConsumptionData(c.getQuantity(), c.getUnitCode(), c.isIncludedInBase(), std == null ? null : optionData(std, matById));
            }
            sels.add(new AttributeSelection(a.getId(), a.getName(), a.isAffectsPrice(), optionData(o, matById), cd));
            selected.add(new SelectedOption(a.getId(), a.getName(), o.getId(), o.getCode(), o.getName(), attrOrder.getOrDefault(a.getId(), 0)));
        }

        // ---- reglas candidatas
        Set<Long> optIds = new HashSet<>(chosen.values());
        Set<Long> gradeIds = new HashSet<>();
        for (AttributeSelection s : sels) if (s.option().gradeId() != null) gradeIds.add(s.option().gradeId());
        Set<Long> selMaterialIds = sels.stream().map(s -> s.option().materialId()).filter(Objects::nonNull).collect(Collectors.toSet());
        List<RuleData> ruleData = optIds.isEmpty() ? List.of() :
                rules.findCandidates(product.getId(), nonEmpty(optIds), nonEmpty(selMaterialIds), nonEmpty(gradeIds)).stream()
                        .map(PricingRule::toData).toList();

        // ---- código y llave de configuración
        String configKey = configKey(size == null ? null : size.getId(), chosen);
        String configCode = configCode(product.getBaseCode(), size, selected);

        BigDecimal saleOverride = overrides.findByProductIdAndConfigKeyAndPriceTypeAndActiveTrue(product.getId(), configKey, PricingOverride.PriceType.SALE_PRICE)
                .map(PricingOverride::getAmount).orElse(null);
        BigDecimal costOverride = overrides.findByProductIdAndConfigKeyAndPriceTypeAndActiveTrue(product.getId(), configKey, PricingOverride.PriceType.COST)
                .map(PricingOverride::getAmount).orElse(null);

        Map<ComponentType, BigDecimal> comps = new EnumMap<>(ComponentType.class);
        for (ProductComponent pc : components.findByProductIdOrderBySortOrderAscIdAsc(product.getId())) {
            comps.merge(ComponentType.valueOf(pc.getComponentType().name()), pc.getCost(), BigDecimal::add);
        }
        CompanySettings cs = settings.entity();
        ProductData pd = new ProductData(product.getId(), product.getName(), product.getBaseCode(),
                PricingMode.valueOf(product.getPricingMode().name()), product.getBaseCost(), product.getFixedPrice(),
                product.getMarkupStrategy() == null ? null : MarkupStrategy.valueOf(product.getMarkupStrategy()), product.getMarkupPercent(),
                product.getPackagingCost(), ChargeMode.valueOf(product.getPackagingMode().name()),
                product.getFreightCost(), ChargeMode.valueOf(product.getFreightMode().name()), product.getSpecialCost(), comps);
        SizeData sd = size == null ? null : new SizeData(size.getId(), size.getCode(), size.getName(), size.getBaseCost(), size.getFixedPrice());
        PricingInput input = new PricingInput(pd, sd, sels, ruleData, saleOverride, costOverride,
                cs.getMarkupStrategy() == null ? null : MarkupStrategy.valueOf(cs.getMarkupStrategy()), cs.getMarkupPercent(),
                cs.getTaxRate(), req.quantity(), req.discountType(), req.discountValue(), pre);
        return new Loaded(product, size, selected, configKey, configCode, input, cs.getTaxRate());
    }

    private static OptionData optionData(AttributeOption o, Map<Long, Material> mats) {
        Material m = o.getMaterialId() == null ? null : mats.get(o.getMaterialId());
        Long grade = o.getMaterialGradeId() != null ? o.getMaterialGradeId() : (m == null ? null : m.getGradeId());
        return new OptionData(o.getId(), o.getCode(), o.getName(), m == null ? null : m.getId(), m == null ? null : m.getName(),
                m == null ? null : m.getUnitPrice(), m == null ? null : m.getUnitCode(), grade);
    }

    /** Llave normalizada independiente del orden: tamaño + pares característica=opción ordenados por id. */
    public static String configKey(Long sizeId, Map<Long, Long> chosen) {
        StringBuilder sb = new StringBuilder("s").append(sizeId == null ? 0 : sizeId);
        new TreeMap<>(chosen).forEach((a, o) -> sb.append('|').append(a).append('=').append(o));
        return sb.toString();
    }

    /** Código comercial determinista: BASE[-TAMAÑO][-OPCIÓN...] en el orden configurado de características. */
    public static String configCode(String baseCode, ProductSize size, List<SelectedOption> selected) {
        StringBuilder sb = new StringBuilder(baseCode);
        if (size != null) sb.append('-').append(size.getCode());
        selected.stream().sorted(Comparator.comparingInt(SelectedOption::sortOrder).thenComparing(SelectedOption::attributeId))
                .forEach(s -> sb.append('-').append(s.optionCode()));
        return sb.toString();
    }

    private static Collection<Long> nonEmpty(Collection<Long> ids) {
        return ids.isEmpty() ? List.of(-1L) : ids;
    }
}
