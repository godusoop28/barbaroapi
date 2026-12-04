package com.barbaro.api.pricing;

import com.barbaro.api.audit.AuditService;
import com.barbaro.api.categories.Category;
import com.barbaro.api.categories.CategoryRepository;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.Codes;
import com.barbaro.api.common.Money;
import com.barbaro.api.common.PageResponse;
import com.barbaro.api.common.Pagination;
import com.barbaro.api.files.FileService;
import com.barbaro.api.materials.Material;
import com.barbaro.api.materials.MaterialRepository;
import com.barbaro.api.materials.MaterialType;
import com.barbaro.api.materials.MaterialTypeRepository;
import com.barbaro.api.products.*;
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
 * Carga desde PostgreSQL la configuración económica del producto y delega en el motor (fuente de verdad de todos los
 * cálculos). Filtra la respuesta según los permisos del usuario.
 *
 * <ul>
 *   <li>Métodos de costo (automático, manual, mixto) con presupuestos de proveedores y materiales por participación
 *       (automático, manual, incluido en un presupuesto, informativo).</li>
 *   <li>Método de precio (automático o manual) y, en automático, la modalidad del producto (calculado, precio base +
 *       ajustes por personalización, precio fijo).</li>
 *   <li>Mano de obra fija (carpintería, tapicería, otros) y opciones personalizables (tela, madera, otros materiales)
 *       elegidas en la partida; flete y emplaye ajustables si el producto lo permite.</li>
 * </ul>
 */
@Service
public class PricingService {
    public static final String ESTIMATE_NOTICE = "Medidas especiales: el costo es una estimación proporcional basada en la medida original, no una cotización confirmada por el proveedor.";
    private static final Set<RuleType> ACTIVE_RULE_TYPES = EnumSet.of(RuleType.UNIT_PRICE, RuleType.PERCENTAGE, RuleType.FIXED_AMOUNT,
            RuleType.PER_UNIT, RuleType.NO_CHANGE);
    private static final int MAX_CANDIDATES = 400;

    private final PricingEngine engine;
    private final PricingRuleRepository rules;
    private final MaterialRepository materials;
    private final MaterialTypeRepository types;
    private final ProductRepository products;
    private final ProductMaterialRepository composition;
    private final ProductCostItemRepository costItems;
    private final ProductLaborRepository laborRepo;
    private final ProductOptionRepository optionRepo;
    private final ProductImageRepository images;
    private final SupplierRepository suppliers;
    private final CategoryRepository categories;
    private final SettingsService settings;
    private final FileService files;
    private final AuditService audit;

    public PricingService(PricingEngine engine, PricingRuleRepository rules, MaterialRepository materials, MaterialTypeRepository types,
                          ProductRepository products, ProductMaterialRepository composition, ProductCostItemRepository costItems,
                          ProductLaborRepository laborRepo, ProductOptionRepository optionRepo, ProductImageRepository images,
                          SupplierRepository suppliers, CategoryRepository categories, SettingsService settings, FileService files,
                          AuditService audit) {
        this.engine = engine;
        this.rules = rules;
        this.materials = materials;
        this.types = types;
        this.products = products;
        this.composition = composition;
        this.costItems = costItems;
        this.laborRepo = laborRepo;
        this.optionRepo = optionRepo;
        this.images = images;
        this.suppliers = suppliers;
        this.categories = categories;
        this.settings = settings;
        this.files = files;
        this.audit = audit;
    }

    // =================================================================== configuración del producto

    /** Opción resuelta: la opción del producto, el material elegido (o null) y su línea para el motor. */
    public record ResolvedOption(ProductOption option, Material material, String typeName, OptionChoice choice) {}

    /**
     * Configuración de una partida: mano de obra fija (no modificable), materiales fijos (con su participación económica),
     * presupuestos, opciones con el material elegido, las mismas opciones con su predeterminado (para el precio base)
     * y los ajustes de flete y emplaye.
     */
    public record Configuration(List<ProductLabor> laborEntities, List<LaborLine> labor, List<MaterialLine> materials,
                                List<CostItemLine> costItems, List<ResolvedOption> options, List<OptionChoice> defaults,
                                BigDecimal freightOverride, BigDecimal packagingOverride, Map<Long, String> supplierNames) {
        public List<OptionChoice> choices() {
            return options.stream().map(ResolvedOption::choice).toList();
        }
        Configuration with(List<MaterialLine> m, List<CostItemLine> i) {
            return new Configuration(laborEntities, labor, m, i, options, defaults, freightOverride, packagingOverride, supplierNames);
        }
    }

    /** Carga la configuración vigente con los predeterminados (ficha, listados). */
    public Configuration defaultConfiguration(Product p, List<ProductMaterial> comp) {
        return configuration(p, comp, null, null, null);
    }

    public Configuration configuration(Product p, List<ProductMaterial> comp, List<SelectionRequest> selections,
                                       BigDecimal freightAmount, BigDecimal packagingAmount) {
        return configuration(p, comp, costItems.findByProductIdOrderBySortOrderAscIdAsc(p.getId()), selections, freightAmount, packagingAmount);
    }

    /**
     * Valida la personalización solicitada: la opción debe pertenecer al producto y el material debe ser compatible
     * (lista explícita o tipo permitido, y activo). Flete/emplaye sólo se ajustan si el producto lo permite.
     */
    public Configuration configuration(Product p, List<ProductMaterial> comp, List<ProductCostItem> pci, List<SelectionRequest> selections,
                                       BigDecimal freightAmount, BigDecimal packagingAmount) {
        List<ProductLabor> laborEntities = laborRepo.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        List<ProductOption> opts = optionRepo.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        Map<Long, Long> chosen = new HashMap<>();
        if (selections != null) {
            Set<Long> ids = opts.stream().map(ProductOption::getId).collect(Collectors.toSet());
            for (SelectionRequest s : selections) {
                if (s == null) continue;
                if (!ids.contains(s.optionId())) throw ApiException.field("selections", "Una opción seleccionada no pertenece al producto " + p.getBaseCode() + ".");
                if (chosen.put(s.optionId(), s.materialId()) != null) throw ApiException.field("selections", "Una opción está repetida en la personalización.");
            }
        }
        Set<Long> materialIds = new HashSet<>();
        comp.forEach(pm -> materialIds.add(pm.getMaterialId()));
        for (ProductOption o : opts) {
            if (o.getDefaultMaterialId() != null) materialIds.add(o.getDefaultMaterialId());
            Long c = chosen.get(o.getId());
            if (c != null) materialIds.add(c);
        }
        Map<Long, Material> mats = materials.findAllById(materialIds).stream().collect(Collectors.toMap(Material::getId, Function.identity()));
        Map<Long, String> typeNames = types.findAll().stream().collect(Collectors.toMap(MaterialType::getId, MaterialType::getName));
        Map<Long, PricingRule> ruleByMaterial = ruleMap(p.getId(), materialIds);

        Map<Long, String> supplierNames = suppliers.findAllById(laborEntities.stream().map(ProductLabor::getSupplierId).filter(Objects::nonNull)
                .collect(Collectors.toSet())).stream().collect(Collectors.toMap(Supplier::getId, Supplier::getTradeName));
        List<LaborLine> labor = laborEntities.stream().map(l -> new LaborLine(l.getConcept(), l.getLabel(), l.getAmount(), l.getSupplierId(),
                l.getSupplierId() == null ? null : supplierNames.get(l.getSupplierId()))).toList();

        List<ResolvedOption> resolved = new ArrayList<>();
        List<OptionChoice> defaults = new ArrayList<>();
        for (ProductOption o : opts) {
            Long selectedId = chosen.getOrDefault(o.getId(), o.getDefaultMaterialId());
            Material selected = selectedId == null ? null : mats.get(selectedId);
            if (selectedId != null && selected == null) throw ApiException.field("selections", "Un material seleccionado no existe.");
            if (selected != null && chosen.containsKey(o.getId())) {
                if (!compatible(o, selected)) {
                    throw ApiException.field("selections", "«" + selected.getName() + "» no es compatible con " + o.getLabel().toLowerCase(Locale.ROOT)
                            + " del producto " + p.getBaseCode() + ".");
                }
                if (!selected.isActive() && !selected.getId().equals(o.getDefaultMaterialId())) {
                    throw ApiException.field("selections", "El material «" + selected.getName() + "» está inactivo.");
                }
            }
            resolved.add(new ResolvedOption(o, selected, selected == null ? null : typeNames.get(selected.getMaterialTypeId()),
                    choice(o, selected, typeNames, ruleByMaterial)));
            Material def = o.getDefaultMaterialId() == null ? null : mats.get(o.getDefaultMaterialId());
            defaults.add(choice(o, def, typeNames, ruleByMaterial));
        }

        BigDecimal freight = override("Flete", freightAmount, p.getFreightCost(), p.isFreightAdjustable());
        BigDecimal packaging = override("Emplaye", packagingAmount, p.getPackagingCost(), p.isPackagingAdjustable());
        List<ProductCostItem> sorted = pci.stream().sorted(Comparator.comparingInt(ProductCostItem::getSortOrder).thenComparing(ProductCostItem::getId,
                Comparator.nullsLast(Comparator.naturalOrder()))).toList();
        return new Configuration(laborEntities, labor, lines(comp, mats, typeNames, ruleByMaterial, concepts(sorted)), itemLines(sorted),
                resolved, defaults, freight, packaging, supplierNames);
    }

    /** ¿El material es elegible para la opción? Lista explícita (si existe) o tipo de material permitido. */
    public static boolean compatible(ProductOption o, Material m) {
        if (!o.getMaterials().isEmpty()) return o.material(m.getId()) != null;
        return o.getTypeIds().contains(m.getMaterialTypeId());
    }

    private static BigDecimal override(String label, BigDecimal requested, BigDecimal productAmount, boolean adjustable) {
        if (requested == null) return null;
        if (requested.signum() < 0) throw ApiException.field(label.equals("Flete") ? "freightAmount" : "packagingAmount", label + ": el importe no puede ser negativo.");
        if (!adjustable && Money.nz(productAmount).compareTo(requested) != 0) {
            throw ApiException.business(label.equals("Flete") ? "FREIGHT_LOCKED" : "PACKAGING_LOCKED",
                    label + ": el producto no permite ajustar este importe al cotizar. Modifícalo desde la ficha del producto.");
        }
        return adjustable ? requested : null;
    }

    private static OptionChoice choice(ProductOption o, Material m, Map<Long, String> typeNames, Map<Long, PricingRule> rules) {
        if (m == null) return new OptionChoice(o.getId(), o.getKind(), o.getLabel(), o.getPricing(), o.isRequired(), null);
        String typeName = typeNames.get(m.getMaterialTypeId());
        MaterialLine line;
        if (o.getPricing() == OptionPricing.PER_PRODUCT) {
            ProductOption.OptionMaterial om = o.material(m.getId());
            line = new MaterialLine(m.getId(), m.getName(), typeName, null, null, null, o.getScaling(), null, m.isActive(), null,
                    CostBasis.PER_PRODUCT, om == null ? null : om.getProductCost());
        } else {
            PricingRule r = rules.get(m.getId());
            String unit = o.getUnitCode() != null ? o.getUnitCode() : m.getUnitCode();
            line = new MaterialLine(m.getId(), m.getName(), typeName, unit, m.getUnitCode(), o.getQuantity(), o.getScaling(), m.getUnitPrice(),
                    m.isActive(), r == null ? null : r.toData(), CostBasis.PER_UNIT, null);
        }
        return new OptionChoice(o.getId(), o.getKind(), o.getLabel(), o.getPricing(), o.isRequired(), line);
    }

    private PricingInput input(Product p, Configuration c, List<OptionChoice> choices, CustomRequest custom, boolean applyTax, int qty,
                               DiscountType dType, BigDecimal dValue, CustomPriceMode priceMode, BigDecimal special) {
        CompanySettings s = settings.entity();
        return new PricingInput(productData(p), c.materials(), c.costItems(), custom, strategy(s.getMarkupStrategy()), s.getMarkupPercent(),
                applyTax, s.getTaxRate(), qty, dType, dValue, priceMode, special, c.labor(), choices, c.defaults(), c.freightOverride(),
                c.packagingOverride());
    }

    private PricingInput input(Product p, Configuration c, CustomRequest custom, boolean applyTax, int qty, DiscountType dType, BigDecimal dValue) {
        return input(p, c, c.choices(), custom, applyTax, qty, dType, dValue, null, null);
    }

    // =================================================================== cálculo

    /**
     * baseline: cálculo a medidas originales y sin ajustes de la partida (sólo cuando se solicitaron medidas o ajustes).
     * lines/items: materiales y presupuestos efectivamente usados (con sustituciones y consumos ajustados).
     */
    public record Calculation(Product product, Category category, List<ProductMaterial> composition, PricingResult result,
                              PricingResult baseline, List<MaterialLine> lines, List<CostItemLine> items, Configuration configuration) {
        public Calculation(Product product, Category category, List<ProductMaterial> composition, PricingResult result, PricingResult baseline) {
            this(product, category, composition, result, baseline, List.of(), List.of(), null);
        }
    }

    @Transactional(readOnly = true)
    public Calculation compute(CalculateRequest req) {
        Product p = products.findById(req.productId()).orElseThrow(() -> ApiException.notFound("El producto"));
        List<ProductMaterial> comp = composition.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        List<ProductCostItem> pci = costItems.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        boolean applyTax = req.applyTax() == null || req.applyTax();
        int qty = req.quantity() == null ? 1 : req.quantity();
        LineOverrides ov = req.overrides() == null || req.overrides().isEmpty() ? null : req.overrides();
        if (ov != null) checkOverridePermissions(ov);
        Configuration base = configuration(p, comp, pci, req.selections(), req.freightAmount(), req.packagingAmount());
        List<MaterialLine> lines = ov == null ? base.materials() : applyMaterialOverrides(p.getId(), base.materials(), ov.materials());
        List<CostItemLine> items = ov == null ? base.costItems() : applyItemOverrides(base.costItems(), ov.costItems());
        Configuration cfg = base.with(lines, items);
        CustomRequest custom = req.customDimensions() == null ? null : req.customDimensions().toModel();
        PricingResult result = engine.calculate(input(p, cfg, cfg.choices(), custom, applyTax, qty, req.discountType(), req.discountValue(),
                ov == null ? null : ov.customPriceMode(), ov == null ? null : ov.specialUnitPrice()));
        PricingResult baseline = custom == null && ov == null ? null : engine.calculate(input(p, base, null, applyTax, 1, null, null));
        if (!p.isActive()) {
            List<Issue> errs = new ArrayList<>(result.errors());
            errs.add(0, new Issue("PRODUCT_INACTIVE", "El producto " + p.getBaseCode() + " está inactivo.", null));
            result = withErrors(result, errs);
        }
        return new Calculation(p, categories.findById(p.getCategoryId()).orElse(null), comp, result, baseline, lines, items, cfg);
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

    /** Resumen a medidas originales con la configuración predeterminada (ficha de producto, listados). */
    @Transactional(readOnly = true)
    public PricingResult summary(Product p, List<ProductMaterial> comp) {
        return summary(p, comp, costItems.findByProductIdOrderBySortOrderAscIdAsc(p.getId()));
    }

    @Transactional(readOnly = true)
    public PricingResult summary(Product p, List<ProductMaterial> comp, List<ProductCostItem> items) {
        return engine.calculate(input(p, configuration(p, comp, items, null, null, null), null, false, 1, null, null));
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
                cr == null ? null : ESTIMATE_NOTICE, r.priceMethod(), r.priceSource(), r.manualPrice(), mats, items,
                r.pricingMode(), r.basePrice(), r.personalizationAdjustment(),
                laborDtos(r.labor(), costs), costs ? r.laborCost() : null, optionDtos(r.options(), costs),
                charge(r.freightMode(), r.freightCost(), p.getFreightCost(), p.isFreightAdjustable(), costs),
                charge(r.packagingMode(), r.packagingCost(), p.getPackagingCost(), p.isPackagingAdjustable(), costs), costs);
    }

    /** Advertencias que ventas puede ver (no revelan costos). */
    private static final Set<String> PUBLIC_WARNINGS = Set.of("COST_PENDING");

    public static List<LaborLineDto> laborDtos(List<LaborResult> list, boolean costs) {
        return list.stream().map(l -> new LaborLineDto(l.concept(), l.label(), l.supplierName(), costs ? l.amount() : null, l.pending())).toList();
    }

    public static List<OptionLineDto> optionDtos(List<OptionResult> list, boolean costs) {
        return list.stream().map(o -> new OptionLineDto(o.optionId(), o.kind(), o.label(), o.materialId(), o.materialName(), o.typeName(),
                o.quantity(), o.unitCode(), costs ? o.unitPrice() : null, costs ? o.amount() : null, o.pending())).toList();
    }

    /** El importe de un cargo independiente es comercial; incluido o absorbido es un costo interno. */
    public static ChargeDto charge(ChargeMode mode, BigDecimal amount, BigDecimal productAmount, boolean adjustable, boolean costs) {
        boolean visible = costs || mode == ChargeMode.SEPARATE_CHARGE;
        boolean adjusted = amount != null && Money.nz(productAmount).compareTo(Money.nz(amount)) != 0;
        String description = switch (mode) {
            case IN_COST -> "Incluido en el precio del producto (no se cobra aparte)";
            case SEPARATE_CHARGE -> "Se cobra como cargo independiente en la cotización";
            case ABSORBED -> "Absorbido por Barbaro (no se cobra)";
        };
        return new ChargeDto(mode, visible ? Money.money(amount) : null, visible ? Money.money(productAmount) : null, adjustable, adjusted, description);
    }

    public static CustomDimensionsDto customDto(CustomResult cr) {
        if (cr == null) return null;
        return new CustomDimensionsDto(cr.referenceDimension(), cr.unit(), cr.originalMeasure(), cr.requestedMeasure(), cr.factor(),
                cr.method(), Dimensions.of(cr.originalDimensions(), cr.unit()), Dimensions.of(cr.requestedDimensions(), cr.unit()),
                cr.requestedDimensions());
    }

    // =================================================================== configurador para cotizar

    /**
     * Lo que necesita la ventana de personalización: mano de obra fija (bloqueada), opciones habilitadas con sus materiales
     * compatibles (clasificación, fotografía, consumo, importe y diferencia de precio comercial), flete y emplaye.
     */
    @Transactional(readOnly = true)
    public ConfiguratorDto configurator(Long productId, boolean applyTax) {
        boolean costs = CurrentUser.has(Perms.COSTS_VIEW);
        Product p = products.findById(productId).orElseThrow(() -> ApiException.notFound("El producto"));
        List<ProductMaterial> comp = composition.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        Configuration cfg = defaultConfiguration(p, comp);
        PricingResult def = engine.calculate(input(p, cfg, null, false, 1, null, null));
        Map<Long, String> typeNames = types.findAll().stream().collect(Collectors.toMap(MaterialType::getId, MaterialType::getName));

        List<ConfiguratorOptionDto> optionDtos = new ArrayList<>();
        for (ResolvedOption ro : cfg.options()) {
            ProductOption o = ro.option();
            List<Material> candidates = candidates(o);
            Map<Long, PricingRule> rulesByMat = ruleMap(p.getId(), candidates.stream().map(Material::getId).collect(Collectors.toSet()));
            List<CandidateDto> list = new ArrayList<>();
            for (Material m : candidates) {
                OptionChoice ch = choice(o, m, typeNames, rulesByMat);
                List<OptionChoice> swapped = cfg.choices().stream().map(x -> x.optionId().equals(o.getId()) ? ch : x).toList();
                PricingResult r = engine.calculate(input(p, cfg, swapped, null, false, 1, null, null, null, null));
                OptionResult or = r.options().stream().filter(x -> o.getId().equals(x.optionId())).findFirst().orElse(null);
                boolean pending = or == null || or.pending();
                String reason = !pending ? null : m.getUnitPrice() == null && o.getPricing() == OptionPricing.CONSUMPTION
                        ? "Precio pendiente en el catálogo de materiales" : o.getPricing() == OptionPricing.PER_PRODUCT
                        ? "Importe pendiente para este mueble" : "Revisa la unidad o la regla de precio del material";
                BigDecimal delta = def.valid() && r.valid() ? r.unitPrice().subtract(def.unitPrice()) : null;
                Long imageId = m.getImageFileId();
                list.add(new CandidateDto(m.getId(), m.getName(), m.getMaterialTypeId(), typeNames.get(m.getMaterialTypeId()),
                        imageId == null ? null : files.dto(imageId), m.getUnitCode(), costs && or != null ? or.unitPrice() : null,
                        costs && or != null ? or.amount() : null, delta, m.getId().equals(o.getDefaultMaterialId()), pending, reason));
            }
            optionDtos.add(new ConfiguratorOptionDto(o.getId(), o.getKind(), o.getLabel(), o.getPricing(), o.getQuantity(),
                    o.getPricing() == OptionPricing.CONSUMPTION ? o.getUnitCode() : null,
                    o.isRequired(), o.getDefaultMaterialId(), list));
        }
        Long mainImage = images.findByProductIdInAndMainTrue(List.of(p.getId())).stream().findFirst().map(ProductImage::getFileId).orElse(null);
        return new ConfiguratorDto(p.getId(), p.getBaseCode(), categories.findById(p.getCategoryId()).map(Category::getName).orElse(null),
                Dimensions.of(p), Dimensions.manufacturingTime(p), mainImage == null ? null : files.dto(mainImage), def.pricingMode(),
                p.getBasePrice(), laborDtos(def.labor(), costs), costs ? def.laborCost() : null, optionDtos,
                charge(def.freightMode(), def.freightCost(), p.getFreightCost(), p.isFreightAdjustable(), costs),
                charge(def.packagingMode(), def.packagingCost(), p.getPackagingCost(), p.isPackagingAdjustable(), costs),
                def.valid(), def.errors(), def.valid() ? def.unitPrice() : null, costs, p.isActive());
    }

    /** Materiales elegibles: la lista explícita o los activos de los tipos permitidos (el predeterminado siempre aparece). */
    private List<Material> candidates(ProductOption o) {
        List<Material> list;
        if (!o.getMaterials().isEmpty()) {
            Map<Long, Material> byId = materials.findAllById(o.getMaterials().stream().map(ProductOption.OptionMaterial::getMaterialId).toList())
                    .stream().collect(Collectors.toMap(Material::getId, Function.identity()));
            list = o.getMaterials().stream().map(om -> byId.get(om.getMaterialId())).filter(Objects::nonNull)
                    .filter(m -> m.isActive() || m.getId().equals(o.getDefaultMaterialId())).toList();
        } else if (o.getTypeIds().isEmpty()) {
            list = List.of();
        } else {
            list = new ArrayList<>(materials.findByMaterialTypeIdInAndActiveTrueOrderByNameAsc(o.getTypeIds()));
            if (o.getDefaultMaterialId() != null && list.stream().noneMatch(m -> m.getId().equals(o.getDefaultMaterialId()))) {
                materials.findById(o.getDefaultMaterialId()).ifPresent(m -> list.add(0, m));
            }
        }
        return list.size() > MAX_CANDIDATES ? list.subList(0, MAX_CANDIDATES) : list;
    }

    // =================================================================== vista previa de la ficha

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
        Set<Long> ids = new HashSet<>(seen);
        List<PreviewOption> opts = req.options() == null ? List.of() : req.options();
        opts.forEach(o -> { if (o.defaultMaterialId() != null) ids.add(o.defaultMaterialId()); });
        Map<Long, Material> mats = materials.findAllById(ids).stream().collect(Collectors.toMap(Material::getId, Function.identity()));
        Map<Long, String> typeNames = types.findAll().stream().collect(Collectors.toMap(MaterialType::getId, MaterialType::getName));
        Map<Long, PricingRule> rulesByMat = ruleMap(req.productId(), ids);
        List<MaterialLine> base = lines(comp, mats, typeNames, rulesByMat, Map.of());
        List<MaterialLine> lines = new ArrayList<>();
        for (int k = 0; k < base.size(); k++) {
            MaterialLine l = base.get(k);
            lines.add(new MaterialLine(l.materialId(), l.name(), l.typeName(), l.unitCode(), l.materialUnitCode(), l.quantity(), l.scaling(),
                    l.materialUnitPrice(), l.materialActive(), l.rule(), l.costBasis(), l.productCost(), l.costMode(), included.get(k), null));
        }
        List<OptionChoice> choices = new ArrayList<>();
        long n = 0;
        for (PreviewOption po : opts) {
            ProductOption o = new ProductOption();
            o.setId(--n);
            o.setKind(po.kind());
            o.setLabel(po.label() == null || po.label().isBlank() ? defaultOptionLabel(po.kind()) : po.label().trim());
            o.setPricing(po.pricing());
            o.setQuantity(po.quantity());
            o.setScaling(po.scaling() == null ? Scaling.LINEAR : po.scaling());
            o.setRequired(true);
            Material m = po.defaultMaterialId() == null ? null : mats.get(po.defaultMaterialId());
            if (m != null && po.pricing() == OptionPricing.PER_PRODUCT) o.getMaterials().add(new ProductOption.OptionMaterial(m.getId(), po.defaultProductCost(), 1));
            if (m != null) o.setUnitCode(m.getUnitCode());
            choices.add(choice(o, m, typeNames, rulesByMat));
        }
        List<LaborLine> labor = req.labor() == null ? List.of() : req.labor().stream()
                .map(l -> new LaborLine(l.concept(), l.label() == null || l.label().isBlank() ? ProductLabor.defaultLabel(l.concept()) : l.label().trim(),
                        l.amount(), null, null)).toList();
        CompanySettings s = settings.entity();
        PricingMode pmode = req.pricingMode() == null ? PricingMode.COST_PLUS : req.pricingMode();
        PriceMethod priceMethod = req.priceMethod() == null ? PriceMethod.AUTOMATIC : req.priceMethod();
        ProductData pd = new ProductData(req.productId(), "el producto", req.markupStrategy(), req.markupStrategy() == null ? null : req.markupPercent(),
                Money.nz(req.packagingCost()), req.packagingMode() == null ? ChargeMode.IN_COST : req.packagingMode(),
                Money.nz(req.freightCost()), req.freightMode() == null ? ChargeMode.IN_COST : req.freightMode(),
                Money.nz(req.logisticsCost()), req.logisticsMode() == null ? ChargeMode.IN_COST : req.logisticsMode(), "cm", null, null,
                req.costMethod() == null ? CostMethod.AUTOMATIC : req.costMethod(), priceMethod, req.manualPrice(), pmode, req.basePrice());
        PricingResult r = engine.calculate(new PricingInput(pd, lines, items, null, strategy(s.getMarkupStrategy()),
                s.getMarkupPercent(), false, s.getTaxRate(), 1, null, null, null, null, labor, choices, choices, null, null));
        boolean profits = CurrentUser.has(Perms.PROFITS_VIEW);
        boolean empty = comp.isEmpty() && items.isEmpty() && labor.isEmpty() && choices.isEmpty();
        List<Issue> errs = r.errors().stream().filter(e -> !"NO_COMPOSITION".equals(e.code()) && !"NO_COST_ITEMS".equals(e.code())).toList();
        boolean priceWithoutCost = priceMethod == PriceMethod.MANUAL || pmode != PricingMode.COST_PLUS;
        return new CompositionPreview(errs.isEmpty() && (!empty || priceWithoutCost), errs, r.materials(), comp.size(),
                r.materialsCost(), r.manufacturingCost(), r.costKnown() ? r.totalCost() : null, r.markupStrategy(), r.markupPercent(),
                errs.isEmpty() ? r.unitPrice() : null,
                r.warnings(), r.costMethod(), r.priceMethod(), r.costKnown() && !empty, r.costItems(), r.costItemsCost(), r.logisticsCost(),
                r.packagingCost(), r.freightCost(), r.suggestedPrice(), errs.isEmpty() ? r.unitPrice() : null,
                profits ? r.estimatedProfit() : null, profits ? r.estimatedMarkupPercent() : null, profits ? r.estimatedMarginPercent() : null,
                r.laborCost(), r.optionsCost(), r.options(), r.packagingMode(), r.freightMode(),
                Money.money(r.separateFreight().add(r.separatePackaging())), pmode, r.basePrice());
    }

    public static String defaultOptionLabel(OptionKind kind) {
        return switch (kind) {
            case FABRIC -> "Tela";
            case WOOD -> "Madera";
            case MATERIAL -> "Material";
        };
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
                p.getCostMethod(), p.getPriceMethod(), p.getManualPrice(),
                p.getPricingMode() == null ? PricingMode.COST_PLUS : p.getPricingMode(), p.getBasePrice());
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

    private static Map<Long, String> concepts(List<ProductCostItem> items) {
        return items.stream().filter(i -> i.getId() != null).collect(Collectors.toMap(ProductCostItem::getId, ProductCostItem::getConcept, (a, b) -> a));
    }

    /** Regla aplicable por material (la del producto tiene prioridad sobre la global). */
    private Map<Long, PricingRule> ruleMap(Long productId, Collection<Long> ids) {
        Map<Long, PricingRule> ruleByMaterial = new HashMap<>();
        if (ids.isEmpty()) return ruleByMaterial;
        for (PricingRule r : rules.findForMaterials(productId == null ? -1L : productId, ids)) {
            PricingRule current = ruleByMaterial.get(r.getMaterialId());
            if (current == null || (current.getProductId() == null && r.getProductId() != null)) ruleByMaterial.put(r.getMaterialId(), r);
        }
        return ruleByMaterial;
    }

    public List<MaterialLine> lines(Long productId, List<ProductMaterial> comp) {
        return lines(productId, comp, productId == null ? List.of() : costItems.findByProductIdOrderBySortOrderAscIdAsc(productId));
    }

    /** Líneas del motor para los materiales fijos: material + regla aplicable + participación económica. */
    public List<MaterialLine> lines(Long productId, List<ProductMaterial> comp, List<ProductCostItem> items) {
        if (comp.isEmpty()) return List.of();
        Set<Long> ids = comp.stream().map(ProductMaterial::getMaterialId).collect(Collectors.toSet());
        Map<Long, Material> mats = materials.findAllById(ids).stream().collect(Collectors.toMap(Material::getId, Function.identity()));
        Map<Long, String> typeNames = types.findAllById(mats.values().stream().map(Material::getMaterialTypeId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(MaterialType::getId, MaterialType::getName));
        return lines(comp, mats, typeNames, ruleMap(productId, ids), concepts(items));
    }

    private static List<MaterialLine> lines(List<ProductMaterial> comp, Map<Long, Material> mats, Map<Long, String> typeNames,
                                            Map<Long, PricingRule> ruleByMaterial, Map<Long, String> concepts) {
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
                r.costItemsCost(), r.logisticsCost(), r.logisticsMode(), r.suggestedPrice(), r.manualPrice(), r.estimatedMarkupPercent(),
                r.labor(), r.laborCost(), r.options(), r.optionsCost(), r.pricingMode(), r.basePrice(), r.personalizationAdjustment());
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
