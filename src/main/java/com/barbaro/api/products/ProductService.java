package com.barbaro.api.products;

import com.barbaro.api.attributes.Attribute;
import com.barbaro.api.attributes.AttributeOption;
import com.barbaro.api.attributes.AttributeOptionRepository;
import com.barbaro.api.attributes.AttributeRepository;
import com.barbaro.api.audit.AuditService;
import com.barbaro.api.categories.Category;
import com.barbaro.api.categories.CategoryRepository;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.Codes;
import com.barbaro.api.common.PageResponse;
import com.barbaro.api.common.Pagination;
import com.barbaro.api.files.FileService;
import com.barbaro.api.files.StoredFile;
import com.barbaro.api.materials.Material;
import com.barbaro.api.materials.MaterialGrade;
import com.barbaro.api.materials.MaterialGradeRepository;
import com.barbaro.api.materials.MaterialRepository;
import com.barbaro.api.pricing.PricingRule;
import com.barbaro.api.pricing.PricingRuleRepository;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import com.barbaro.api.settings.SettingsService;
import com.barbaro.api.suppliers.Supplier;
import com.barbaro.api.suppliers.SupplierProduct;
import com.barbaro.api.suppliers.SupplierProductRepository;
import com.barbaro.api.suppliers.SupplierRepository;
import com.barbaro.api.users.User;
import com.barbaro.api.users.UserRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.barbaro.api.products.ProductDtos.*;

@Service
public class ProductService {
    private final ProductRepository products;
    private final ProductImageRepository images;
    private final ProductComponentRepository components;
    private final ProductSizeRepository sizes;
    private final ProductAttributeRepository productAttributes;
    private final MaterialConsumptionRepository consumptions;
    private final VariantConstraintRepository constraints;
    private final ProductVariantRepository variants;
    private final VariantService variantService;
    private final CategoryRepository categories;
    private final AttributeRepository attributes;
    private final AttributeOptionRepository options;
    private final MaterialRepository materials;
    private final MaterialGradeRepository grades;
    private final SupplierRepository suppliers;
    private final SupplierProductRepository supplierProducts;
    private final PricingRuleRepository rules;
    private final UserRepository users;
    private final FileService files;
    private final SettingsService settings;
    private final AuditService audit;
    private final JdbcTemplate jdbc;

    public ProductService(ProductRepository products, ProductImageRepository images, ProductComponentRepository components,
                          ProductSizeRepository sizes, ProductAttributeRepository productAttributes,
                          MaterialConsumptionRepository consumptions, VariantConstraintRepository constraints,
                          ProductVariantRepository variants, VariantService variantService, CategoryRepository categories,
                          AttributeRepository attributes, AttributeOptionRepository options, MaterialRepository materials,
                          MaterialGradeRepository grades, SupplierRepository suppliers, SupplierProductRepository supplierProducts,
                          PricingRuleRepository rules, UserRepository users, FileService files, SettingsService settings,
                          AuditService audit, JdbcTemplate jdbc) {
        this.products = products;
        this.images = images;
        this.components = components;
        this.sizes = sizes;
        this.productAttributes = productAttributes;
        this.consumptions = consumptions;
        this.constraints = constraints;
        this.variants = variants;
        this.variantService = variantService;
        this.categories = categories;
        this.attributes = attributes;
        this.options = options;
        this.materials = materials;
        this.grades = grades;
        this.suppliers = suppliers;
        this.supplierProducts = supplierProducts;
        this.rules = rules;
        this.users = users;
        this.files = files;
        this.settings = settings;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    // =================================================================== consulta

    @Transactional(readOnly = true)
    public PageResponse<ProductListItem> list(String q, Long categoryId, Boolean active, Long materialId, Long supplierId,
                                              Integer page, Integer size, String sort) {
        var pageable = Pagination.of(page, size, sort, Set.of("name", "baseCode", "updatedAt", "createdAt"), "baseCode,asc");
        var result = products.search(Codes.like(q), categoryId, active, materialId, supplierId, pageable);
        List<Product> list = result.getContent();
        Map<Long, String> catNames = categories.findAllById(list.stream().map(Product::getCategoryId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Category::getId, Category::getName));
        Map<Long, Long> mainImages = images.findByProductIdInAndMainTrue(list.stream().map(Product::getId).toList()).stream()
                .collect(Collectors.toMap(ProductImage::getProductId, ProductImage::getFileId, (a, b) -> a));
        Map<Long, Integer> sizeCounts = new HashMap<>();
        if (!list.isEmpty()) {
            jdbc.query("select product_id, count(*) from product_sizes where active and product_id = any(?) group by product_id",
                    rs -> { sizeCounts.put(rs.getLong(1), rs.getInt(2)); },
                    (Object) list.stream().map(Product::getId).toArray(Long[]::new));
        }
        List<ProductListItem> items = list.stream().map(p -> new ProductListItem(p.getId(), p.getBaseCode(), p.getName(),
                p.getCategoryId(), catNames.get(p.getCategoryId()), p.isActive(),
                mainImages.containsKey(p.getId()) ? files.dto(mainImages.get(p.getId())) : null, p.getPricingMode().name(),
                p.getPricingMode() == Product.PricingMode.FIXED_PRICE ? p.getFixedPrice() : null,
                sizeCounts.getOrDefault(p.getId(), 0), p.getManufacturingDays(), p.getUpdatedAt())).toList();
        return PageResponse.of(result, items);
    }

    @Transactional(readOnly = true)
    public ProductDetail get(Long id) {
        return detail(find(id));
    }

    @Transactional(readOnly = true)
    public ConfiguratorData configurator(Long id) {
        Product p = find(id);
        Category c = categories.findById(p.getCategoryId()).orElse(null);
        List<SizeDto> sz = sizeDtos(p, sizes.findByProductIdOrderBySortOrderAscIdAsc(id)).stream().filter(SizeDto::active)
                .map(s -> new SizeDto(s.id(), s.code(), s.name(), null, s.fixedPrice(), s.length(), s.width(), s.height(), s.depth(),
                        s.diameter(), s.sortOrder(), s.active(), s.dimensionsText())).toList();
        List<ProductAttributeDto> attrs = attributeDtos(id).stream().filter(ProductAttributeDto::attributeActive)
                .map(a -> new ProductAttributeDto(a.id(), a.attributeId(), a.attributeName(), a.attributeCode(), a.required(),
                        a.defaultOptionId(), a.sortOrder(), a.affectsPrice(), true,
                        a.options().stream().filter(o -> o.active() && o.optionActive()).toList())).toList();
        return new ConfiguratorData(p.getId(), p.getBaseCode(), p.getName(), c == null ? null : c.getName(), p.getDescription(),
                p.getCommercialDescription(), Dimensions.forSize(p, null), imageDtos(id), sz, attrs, constraintDtos(id), p.isActive());
    }

    @Transactional(readOnly = true)
    public PageResponse<VariantDto> variants(Long id, Integer page, Integer size) {
        find(id);
        var result = variants.findByProductIdOrderByCreatedAtDesc(id, PageRequest.of(page == null ? 0 : page, size == null ? 20 : Math.min(size, 100)));
        Map<Long, String> sizeNames = sizes.findByProductIdOrderBySortOrderAscIdAsc(id).stream().collect(Collectors.toMap(ProductSize::getId, ProductSize::getName));
        List<VariantDto> items = result.getContent().stream().map(v -> {
            List<String> opts = jdbc.queryForList("""
                    select a.name || ': ' || o.name from variant_option_values vov
                    join attributes a on a.id = vov.attribute_id join attribute_options o on o.id = vov.option_id
                    where vov.variant_id = ? order by a.sort_order, a.name""", String.class, v.getId());
            return new VariantDto(v.getId(), v.getConfigCode(), v.getSizeId(), v.getSizeId() == null ? null : sizeNames.get(v.getSizeId()), opts, v.getCreatedAt());
        }).toList();
        return PageResponse.of(result, items);
    }

    /** Interpreta un código (base o completo) y devuelve el producto con la configuración que representa. */
    @Transactional(readOnly = true)
    public LookupResult lookup(String rawCode) {
        String code = Codes.normalize(rawCode);
        if (code == null || code.isEmpty()) throw ApiException.field("code", "Escribe un código.");
        var variant = variants.findByConfigCode(code);
        if (variant.isPresent()) {
            ProductVariant v = variant.get();
            Product p = find(v.getProductId());
            List<LookupSelection> sel = variantService.optionValues(v.getId()).stream()
                    .map(r -> new LookupSelection((Long) r[0], (Long) r[1])).toList();
            return new LookupResult(p.getId(), p.getBaseCode(), p.getName(), v.getSizeId(), sel, true, v.getConfigCode());
        }
        for (Product p : products.findByCodePrefix(code)) {
            String rest = code.substring(p.getBaseCode().length());
            if (!rest.isEmpty() && !rest.startsWith("-")) continue;
            List<String> segments = rest.isEmpty() ? List.of() : Arrays.stream(rest.substring(1).split("-")).filter(s -> !s.isEmpty()).toList();
            List<ProductSize> productSizes = sizes.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
            List<ProductAttribute> pas = productAttributes.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
            Map<Long, AttributeOption> opts = options.findAllById(pas.stream().flatMap(pa -> pa.getOptions().stream())
                    .map(ProductAttribute.AllowedOption::getOptionId).toList()).stream().collect(Collectors.toMap(AttributeOption::getId, Function.identity()));
            Long sizeId = null;
            List<LookupSelection> sel = new ArrayList<>();
            int attrIdx = 0;
            boolean complete = true;
            for (String seg : segments) {
                if (sizeId == null && sel.isEmpty()) {
                    Optional<ProductSize> s = productSizes.stream().filter(x -> x.getCode().equals(seg)).findFirst();
                    if (s.isPresent()) {
                        sizeId = s.get().getId();
                        continue;
                    }
                }
                boolean matched = false;
                for (int i = attrIdx; i < pas.size() && !matched; i++) {
                    ProductAttribute pa = pas.get(i);
                    for (ProductAttribute.AllowedOption ao : pa.getOptions()) {
                        AttributeOption o = opts.get(ao.getOptionId());
                        if (o != null && o.getCode().equals(seg)) {
                            sel.add(new LookupSelection(pa.getAttributeId(), o.getId()));
                            attrIdx = i + 1;
                            matched = true;
                            break;
                        }
                    }
                }
                if (!matched) complete = false;
            }
            if (!complete && !segments.isEmpty()) continue;
            return new LookupResult(p.getId(), p.getBaseCode(), p.getName(), sizeId, sel, segments.isEmpty() || complete, code);
        }
        throw ApiException.notFound("El producto con código " + code);
    }

    @Transactional(readOnly = true)
    public String nextBaseCode(Long categoryId) {
        Category c = categories.findById(categoryId).orElseThrow(() -> ApiException.notFound("La categoría"));
        int n = c.getNextModelNumber();
        String code;
        do {
            code = c.getCode() + "-" + String.format("%03d", n++);
        } while (products.findByBaseCode(code).isPresent());
        return code;
    }

    // =================================================================== alta y edición

    @Transactional
    public ProductDetail create(ProductRequest req) {
        Product p = new Product();
        p.setCreatedBy(CurrentUser.id());
        p.setUpdatedBy(CurrentUser.id());
        Category c = categories.findForUpdate(req.categoryId()).orElseThrow(() -> ApiException.field("categoryId", "La categoría no existe."));
        if (req.baseCode() != null && !req.baseCode().isBlank()) {
            p.setBaseCode(validBaseCode(req.baseCode(), null)); // se conserva el código original de BÁRBARO
        } else {
            p.setBaseCode(generateBaseCode(c));
        }
        applyGeneral(p, req);
        applyEconomics(p, req, true);
        products.save(p);
        audit.record("PRODUCT_CREATED", "PRODUCT", p.getId(), "Creó el producto " + p.getBaseCode() + " — " + p.getName());
        return detail(p);
    }

    @Transactional
    public ProductDetail update(Long id, ProductRequest req) {
        Product p = find(id);
        checkVersion(p.getVersion(), req.version());
        Map<String, Object> beforeEco = economics(p);
        if (req.baseCode() != null && !req.baseCode().isBlank() && !Codes.normalize(req.baseCode()).equals(p.getBaseCode())) {
            // Los códigos de configuración ya emitidos en cotizaciones/pedidos se conservan en sus snapshots.
            p.setBaseCode(validBaseCode(req.baseCode(), id));
        }
        if (!p.getCategoryId().equals(req.categoryId())) {
            categories.findById(req.categoryId()).orElseThrow(() -> ApiException.field("categoryId", "La categoría no existe."));
        }
        applyGeneral(p, req);
        applyEconomics(p, req, false);
        p.setUpdatedBy(CurrentUser.id());
        products.saveAndFlush(p);
        Map<String, Object> afterEco = economics(p);
        if (!beforeEco.equals(afterEco)) {
            audit.record("PRODUCT_PRICE_CHANGED", "PRODUCT", id, "Cambió costos/precio del producto " + p.getBaseCode(), beforeEco, afterEco);
        }
        audit.record("PRODUCT_UPDATED", "PRODUCT", id, "Modificó el producto " + p.getBaseCode() + " — " + p.getName());
        return detail(p);
    }

    private void applyGeneral(Product p, ProductRequest req) {
        p.setName(req.name().trim());
        p.setCategoryId(req.categoryId());
        p.setDescription(Codes.blankToNull(req.description()));
        p.setCommercialDescription(Codes.blankToNull(req.commercialDescription()));
        p.setManufacturingDays(req.manufacturingDays());
        p.setInternalNotes(Codes.blankToNull(req.internalNotes()));
        p.setDimensionUnit(req.dimensionUnit() == null ? "cm" : req.dimensionUnit());
        p.setLength(req.length());
        p.setWidth(req.width());
        p.setHeight(req.height());
        p.setDepth(req.depth());
        p.setDiameter(req.diameter());
        p.setSpecialDimensions(Codes.blankToNull(req.specialDimensions()));
    }

    /**
     * Costos y estrategia de precio. Sólo PRICING_MANAGE puede modificarlos; para otros usuarios
     * los valores recibidos se ignoran si no cambian y se rechazan si intentan cambiarlos.
     */
    private void applyEconomics(Product p, ProductRequest req, boolean creating) {
        boolean canManage = CurrentUser.has(Perms.PRICING_MANAGE);
        Product.PricingMode mode = req.pricingMode() == null ? p.getPricingMode() : Product.PricingMode.valueOf(req.pricingMode());
        boolean changes = mode != p.getPricingMode()
                || differs(req.baseCost(), p.getBaseCost()) || differs(req.fixedPrice(), p.getFixedPrice())
                || !Objects.equals(Codes.blankToNull(req.markupStrategy()), p.getMarkupStrategy()) || differs(req.markupPercent(), p.getMarkupPercent())
                || differs(nz(req.packagingCost()), p.getPackagingCost()) || differs(nz(req.freightCost()), p.getFreightCost())
                || differs(nz(req.specialCost()), p.getSpecialCost())
                || (req.packagingMode() != null && !req.packagingMode().equals(p.getPackagingMode().name()))
                || (req.freightMode() != null && !req.freightMode().equals(p.getFreightMode().name()));
        if (!changes) return;
        if (!canManage) {
            boolean onlyNulls = req.baseCost() == null && req.fixedPrice() == null && req.markupStrategy() == null && req.markupPercent() == null
                    && req.packagingCost() == null && req.freightCost() == null && req.specialCost() == null;
            if (onlyNulls && !creating) return; // usuario sin acceso a costos: no envía esos campos
            if (onlyNulls && mode == p.getPricingMode()) return;
            throw ApiException.forbidden("No tienes permiso para modificar costos o precios.");
        }
        String strategy = Codes.blankToNull(req.markupStrategy());
        if ((strategy == null) != (req.markupPercent() == null)) {
            throw ApiException.field("markupPercent", "Indica la estrategia y el porcentaje juntos, o deja ambos vacíos para usar la configuración general.");
        }
        if ("MARGIN_ON_SALE".equals(strategy) && req.markupPercent().compareTo(new BigDecimal("100")) >= 0) {
            throw ApiException.field("markupPercent", "El margen sobre venta debe ser menor a 100%.");
        }
        p.setPricingMode(mode);
        p.setBaseCost(req.baseCost());
        p.setFixedPrice(req.fixedPrice());
        p.setMarkupStrategy(strategy);
        p.setMarkupPercent(strategy == null ? null : req.markupPercent());
        p.setPackagingCost(nz(req.packagingCost()));
        if (req.packagingMode() != null) p.setPackagingMode(Product.ChargeMode.valueOf(req.packagingMode()));
        p.setFreightCost(nz(req.freightCost()));
        if (req.freightMode() != null) p.setFreightMode(Product.ChargeMode.valueOf(req.freightMode()));
        p.setSpecialCost(nz(req.specialCost()));
        p.setSpecialCostNotes(Codes.blankToNull(req.specialCostNotes()));
    }

    @Transactional
    public ProductDetail setStatus(Long id, boolean active) {
        Product p = find(id);
        p.setActive(active);
        p.setUpdatedBy(CurrentUser.id());
        products.save(p);
        audit.record(active ? "PRODUCT_ENABLED" : "PRODUCT_DISABLED", "PRODUCT", id,
                (active ? "Reactivó" : "Desactivó") + " el producto " + p.getBaseCode());
        return detail(p);
    }

    // =================================================================== tamaños

    @Transactional
    public ProductDetail replaceSizes(Long id, SizesRequest req) {
        Product p = find(id);
        boolean canPrice = CurrentUser.has(Perms.PRICING_MANAGE);
        Map<Long, ProductSize> existing = sizes.findByProductIdOrderBySortOrderAscIdAsc(id).stream()
                .collect(Collectors.toMap(ProductSize::getId, Function.identity()));
        Set<String> codes = new HashSet<>();
        Set<Long> kept = new HashSet<>();
        int order = 1;
        for (SizeItem it : req.sizes()) {
            String code = Codes.segment(it.code());
            if (code == null || !code.matches("^[A-Z0-9]{1,10}$")) throw ApiException.field("sizes", "El código de tamaño «" + it.code() + "» no es válido (ej. 3P, KING).");
            if (!codes.add(code)) throw ApiException.field("sizes", "El código de tamaño " + code + " está repetido.");
            ProductSize s = it.id() != null ? existing.get(it.id()) : null;
            if (it.id() != null && s == null) throw ApiException.field("sizes", "Uno de los tamaños no pertenece al producto.");
            if (s == null) {
                s = new ProductSize();
                s.setProductId(id);
            }
            boolean priceChange = differs(it.baseCost(), s.getBaseCost()) || differs(it.fixedPrice(), s.getFixedPrice());
            if (priceChange && !canPrice) {
                if (it.baseCost() != null || it.fixedPrice() != null || s.getId() == null) {
                    if (it.baseCost() != null || it.fixedPrice() != null) throw ApiException.forbidden("No tienes permiso para modificar costos o precios.");
                }
            } else if (priceChange) {
                s.setBaseCost(it.baseCost());
                s.setFixedPrice(it.fixedPrice());
            }
            s.setCode(code);
            s.setName(it.name().trim());
            s.setLength(it.length());
            s.setWidth(it.width());
            s.setHeight(it.height());
            s.setDepth(it.depth());
            s.setDiameter(it.diameter());
            s.setActive(it.active() == null || it.active());
            s.setSortOrder(order++);
            sizes.save(s);
            kept.add(s.getId());
        }
        sizes.flush();
        for (ProductSize s : existing.values()) {
            if (kept.contains(s.getId())) continue;
            if (sizeInUse(s.getId())) {
                s.setActive(false); // tiene historial: se desactiva, no se elimina
                sizes.save(s);
            } else {
                consumptions.findByProductId(id).stream().filter(c -> s.getId().equals(c.getSizeId())).forEach(consumptions::delete);
                sizes.delete(s);
            }
        }
        touch(p, "Actualizó los tamaños de " + p.getBaseCode());
        return detail(p);
    }

    private boolean sizeInUse(Long sizeId) {
        Boolean used = jdbc.queryForObject("""
                select exists(select 1 from quotation_items where size_id = ?) or exists(select 1 from product_variants where size_id = ?)
                    or exists(select 1 from pricing_rules where size_id = ?)""", Boolean.class, sizeId, sizeId, sizeId);
        return Boolean.TRUE.equals(used);
    }

    // =================================================================== componentes de costo

    @Transactional
    public ProductDetail replaceComponents(Long id, ComponentsRequest req) {
        CurrentUser.require(Perms.PRICING_MANAGE);
        Product p = find(id);
        List<Map<String, Object>> before = components.findByProductIdOrderBySortOrderAscIdAsc(id).stream()
                .map(c -> Map.<String, Object>of("type", c.getComponentType().name(), "cost", c.getCost())).toList();
        components.deleteByProductId(id);
        components.flush();
        int order = 1;
        for (ComponentItem it : req.components()) {
            ProductComponent c = new ProductComponent();
            c.setProductId(id);
            c.setComponentType(ProductComponent.Type.valueOf(it.componentType()));
            c.setName(it.name().trim());
            c.setCost(it.cost());
            c.setSortOrder(order++);
            components.save(c);
        }
        BigDecimal sum = req.components().stream().map(ComponentItem::cost).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (p.getBaseCost() != null && sum.compareTo(p.getBaseCost()) > 0) {
            throw ApiException.field("components", "La suma de los componentes ($" + sum.toPlainString()
                    + ") no puede ser mayor al costo base ($" + p.getBaseCost().toPlainString() + ").");
        }
        audit.record("PRODUCT_PRICE_CHANGED", "PRODUCT", id, "Actualizó el desglose de costos de " + p.getBaseCode(), before,
                req.components().stream().map(c -> Map.<String, Object>of("type", c.componentType(), "cost", c.cost())).toList());
        touch(p, null);
        return detail(p);
    }

    // =================================================================== características

    @Transactional
    public ProductDetail replaceAttributes(Long id, AttributesRequest req) {
        Product p = find(id);
        Map<Long, ProductAttribute> existing = productAttributes.findByProductIdOrderBySortOrderAscIdAsc(id).stream()
                .collect(Collectors.toMap(ProductAttribute::getAttributeId, Function.identity()));
        Set<Long> seen = new HashSet<>();
        int order = 1;
        for (AttributeItem it : req.attributes()) {
            if (!seen.add(it.attributeId())) throw ApiException.field("attributes", "Una característica está repetida.");
            Attribute a = attributes.findById(it.attributeId()).orElseThrow(() -> ApiException.field("attributes", "Una característica no existe."));
            Map<Long, AttributeOption> attrOptions = options.findByAttributeIdOrderBySortOrderAscNameAsc(a.getId()).stream()
                    .collect(Collectors.toMap(AttributeOption::getId, Function.identity()));
            ProductAttribute pa = existing.getOrDefault(it.attributeId(), new ProductAttribute());
            pa.setProductId(id);
            pa.setAttributeId(a.getId());
            pa.setRequired(it.required() == null || it.required());
            pa.setSortOrder(order++);
            Set<ProductAttribute.AllowedOption> allowed = new HashSet<>();
            for (AllowedOptionItem o : it.options()) {
                if (!attrOptions.containsKey(o.optionId())) throw ApiException.field("attributes", "Una opción no pertenece a " + a.getName() + ".");
                allowed.add(new ProductAttribute.AllowedOption(o.optionId(), o.active() == null || o.active()));
            }
            if (it.defaultOptionId() != null && allowed.stream().noneMatch(o -> o.getOptionId().equals(it.defaultOptionId()))) {
                throw ApiException.field("attributes", "La opción predeterminada de " + a.getName() + " debe estar entre las permitidas.");
            }
            pa.setDefaultOptionId(it.defaultOptionId());
            pa.getOptions().clear();
            pa.getOptions().addAll(allowed);
            productAttributes.save(pa);
        }
        for (ProductAttribute pa : existing.values()) {
            if (!seen.contains(pa.getAttributeId())) {
                consumptions.findByProductId(id).stream().filter(c -> c.getAttributeId().equals(pa.getAttributeId())).forEach(consumptions::delete);
                productAttributes.delete(pa);
            }
        }
        touch(p, "Actualizó las características de " + p.getBaseCode());
        return detail(p);
    }

    // =================================================================== consumos

    @Transactional
    public ProductDetail replaceConsumptions(Long id, ConsumptionsRequest req) {
        Product p = find(id);
        Map<Long, ProductAttribute> pas = productAttributes.findByProductIdOrderBySortOrderAscIdAsc(id).stream()
                .collect(Collectors.toMap(ProductAttribute::getAttributeId, Function.identity()));
        Set<Long> sizeIds = sizes.findByProductIdOrderBySortOrderAscIdAsc(id).stream().map(ProductSize::getId).collect(Collectors.toSet());
        Set<String> keys = new HashSet<>();
        List<MaterialConsumption> toSave = new ArrayList<>();
        for (ConsumptionItem it : req.consumptions()) {
            ProductAttribute pa = pas.get(it.attributeId());
            if (pa == null) throw ApiException.field("consumptions", "El consumo debe corresponder a una característica asignada al producto.");
            if (it.sizeId() != null && !sizeIds.contains(it.sizeId())) throw ApiException.field("consumptions", "Un tamaño no pertenece al producto.");
            if (!keys.add(it.attributeId() + ":" + it.sizeId())) throw ApiException.field("consumptions", "Hay consumos repetidos para la misma característica y tamaño.");
            boolean included = Boolean.TRUE.equals(it.includedInBase());
            if (included && it.standardOptionId() == null) {
                throw ApiException.field("consumptions", "Si el costo base incluye el material, indica cuál es el material estándar.");
            }
            if (it.standardOptionId() != null && pa.getOptions().stream().noneMatch(o -> o.getOptionId().equals(it.standardOptionId()))) {
                throw ApiException.field("consumptions", "El material estándar debe ser una opción permitida de la característica.");
            }
            Integer unit = jdbc.queryForObject("select count(*) from measurement_units where code = ?", Integer.class, it.unitCode());
            if (unit == null || unit == 0) throw ApiException.field("consumptions", "La unidad " + it.unitCode() + " no existe.");
            MaterialConsumption c = new MaterialConsumption();
            c.setProductId(id);
            c.setSizeId(it.sizeId());
            c.setAttributeId(it.attributeId());
            c.setQuantity(it.quantity());
            c.setUnitCode(it.unitCode());
            c.setIncludedInBase(included);
            c.setStandardOptionId(it.standardOptionId());
            c.setNotes(Codes.blankToNull(it.notes()));
            toSave.add(c);
        }
        consumptions.deleteByProductId(id);
        consumptions.flush();
        consumptions.saveAll(toSave);
        touch(p, "Actualizó los consumos de material de " + p.getBaseCode());
        return detail(p);
    }

    // =================================================================== restricciones

    @Transactional
    public ProductDetail replaceConstraints(Long id, ConstraintsRequest req) {
        Product p = find(id);
        Set<Long> allowedOptions = productAttributes.findByProductIdOrderBySortOrderAscIdAsc(id).stream()
                .flatMap(pa -> pa.getOptions().stream()).map(ProductAttribute.AllowedOption::getOptionId).collect(Collectors.toSet());
        Set<Long> sizeIds = sizes.findByProductIdOrderBySortOrderAscIdAsc(id).stream().map(ProductSize::getId).collect(Collectors.toSet());
        List<VariantConstraint> list = new ArrayList<>();
        for (ConstraintItem it : req.constraints()) {
            if (!allowedOptions.contains(it.optionAId()) || (it.optionBId() != null && !allowedOptions.contains(it.optionBId()))) {
                throw ApiException.field("constraints", "Las restricciones deben usar opciones permitidas del producto.");
            }
            if (it.optionBId() == null && it.sizeId() == null) throw ApiException.field("constraints", "Indica la opción o el tamaño incompatible.");
            if (it.optionAId().equals(it.optionBId())) throw ApiException.field("constraints", "Una opción no puede ser incompatible consigo misma.");
            if (it.sizeId() != null && !sizeIds.contains(it.sizeId())) throw ApiException.field("constraints", "El tamaño no pertenece al producto.");
            VariantConstraint vc = new VariantConstraint();
            vc.setProductId(id);
            vc.setOptionAId(it.optionAId());
            vc.setOptionBId(it.optionBId());
            vc.setSizeId(it.sizeId());
            vc.setReason(it.reason().trim());
            list.add(vc);
        }
        constraints.deleteByProductId(id);
        constraints.flush();
        constraints.saveAll(list);
        touch(p, "Actualizó las combinaciones restringidas de " + p.getBaseCode());
        return detail(p);
    }

    // =================================================================== proveedores

    @Transactional
    public ProductDetail replaceSuppliers(Long id, SuppliersRequest req) {
        Product p = find(id);
        boolean costs = CurrentUser.has(Perms.PRICING_MANAGE) || CurrentUser.has(Perms.COSTS_VIEW);
        Map<Long, SupplierProduct> existing = supplierProducts.findByProductId(id).stream()
                .collect(Collectors.toMap(SupplierProduct::getSupplierId, Function.identity()));
        supplierProducts.deleteByProductId(id);
        supplierProducts.flush();
        Set<Long> seen = new HashSet<>();
        for (SupplierItem it : req.suppliers()) {
            if (!seen.add(it.supplierId())) throw ApiException.field("suppliers", "Un proveedor está repetido.");
            if (!suppliers.existsById(it.supplierId())) throw ApiException.field("suppliers", "Un proveedor no existe.");
            SupplierProduct sp = new SupplierProduct();
            sp.setSupplierId(it.supplierId());
            sp.setProductId(id);
            sp.setCost(costs ? it.cost() : Optional.ofNullable(existing.get(it.supplierId())).map(SupplierProduct::getCost).orElse(null));
            sp.setLeadTimeDays(it.leadTimeDays());
            sp.setNotes(Codes.blankToNull(it.notes()));
            supplierProducts.save(sp);
        }
        touch(p, "Actualizó los proveedores de " + p.getBaseCode());
        return detail(p);
    }

    // =================================================================== fotografías

    @Transactional
    public ProductDetail addImage(Long id, ImageRequest req) {
        Product p = find(id);
        files.link(req.fileId(), StoredFile.Purpose.PRODUCT_IMAGE);
        List<ProductImage> current = images.findByProductIdOrderBySortOrderAscIdAsc(id);
        if (current.size() >= 30) throw ApiException.business("El producto ya tiene el máximo de 30 fotografías.");
        boolean main = Boolean.TRUE.equals(req.main()) || current.isEmpty();
        if (main) clearMain(current);
        ProductImage img = new ProductImage();
        img.setProductId(id);
        img.setFileId(req.fileId());
        img.setMain(main);
        img.setCaption(Codes.blankToNull(req.caption()));
        img.setSortOrder(current.size() + 1);
        images.save(img);
        touch(p, "Agregó una fotografía a " + p.getBaseCode());
        return detail(p);
    }

    @Transactional
    public ProductDetail updateImage(Long id, Long imageId, ImageUpdateRequest req) {
        Product p = find(id);
        List<ProductImage> current = images.findByProductIdOrderBySortOrderAscIdAsc(id);
        ProductImage img = current.stream().filter(i -> i.getId().equals(imageId)).findFirst()
                .orElseThrow(() -> ApiException.notFound("La fotografía"));
        if (Boolean.TRUE.equals(req.main())) {
            clearMain(current);
            img.setMain(true);
        }
        if (req.sortOrder() != null) img.setSortOrder(req.sortOrder());
        if (req.caption() != null) img.setCaption(Codes.blankToNull(req.caption()));
        images.save(img);
        touch(p, null);
        return detail(p);
    }

    @Transactional
    public ProductDetail removeImage(Long id, Long imageId) {
        Product p = find(id);
        List<ProductImage> current = images.findByProductIdOrderBySortOrderAscIdAsc(id);
        ProductImage img = current.stream().filter(i -> i.getId().equals(imageId)).findFirst()
                .orElseThrow(() -> ApiException.notFound("La fotografía"));
        images.delete(img);
        images.flush();
        Boolean stillUsed = jdbc.queryForObject("select exists(select 1 from product_images where file_id = ?)", Boolean.class, img.getFileId());
        if (!Boolean.TRUE.equals(stillUsed)) files.unlink(img.getFileId());
        if (img.isMain()) {
            current.stream().filter(i -> !i.getId().equals(imageId)).findFirst().ifPresent(i -> {
                i.setMain(true);
                images.save(i);
            });
        }
        touch(p, "Eliminó una fotografía de " + p.getBaseCode());
        return detail(p);
    }

    private void clearMain(List<ProductImage> current) {
        current.stream().filter(ProductImage::isMain).forEach(i -> {
            i.setMain(false);
            images.saveAndFlush(i);
        });
    }

    // =================================================================== duplicar

    @Transactional
    public ProductDetail duplicate(Long id, DuplicateRequest req) {
        Product src = find(id);
        Category c = categories.findForUpdate(src.getCategoryId()).orElseThrow();
        Product p = new Product();
        p.setBaseCode(req != null && req.baseCode() != null && !req.baseCode().isBlank() ? validBaseCode(req.baseCode(), null) : generateBaseCode(c));
        p.setName(req != null && req.name() != null && !req.name().isBlank() ? req.name().trim() : src.getName() + " (copia)");
        p.setCategoryId(src.getCategoryId());
        p.setDescription(src.getDescription());
        p.setCommercialDescription(src.getCommercialDescription());
        p.setActive(false); // la copia inicia inactiva para revisarla antes de cotizar
        p.setManufacturingDays(src.getManufacturingDays());
        p.setInternalNotes(src.getInternalNotes());
        p.setDimensionUnit(src.getDimensionUnit());
        p.setLength(src.getLength());
        p.setWidth(src.getWidth());
        p.setHeight(src.getHeight());
        p.setDepth(src.getDepth());
        p.setDiameter(src.getDiameter());
        p.setSpecialDimensions(src.getSpecialDimensions());
        p.setPricingMode(src.getPricingMode());
        p.setBaseCost(src.getBaseCost());
        p.setFixedPrice(src.getFixedPrice());
        p.setMarkupStrategy(src.getMarkupStrategy());
        p.setMarkupPercent(src.getMarkupPercent());
        p.setPackagingCost(src.getPackagingCost());
        p.setPackagingMode(src.getPackagingMode());
        p.setFreightCost(src.getFreightCost());
        p.setFreightMode(src.getFreightMode());
        p.setSpecialCost(src.getSpecialCost());
        p.setSpecialCostNotes(src.getSpecialCostNotes());
        p.setCreatedBy(CurrentUser.id());
        p.setUpdatedBy(CurrentUser.id());
        products.save(p);

        Map<Long, Long> sizeMap = new HashMap<>();
        for (ProductSize s : sizes.findByProductIdOrderBySortOrderAscIdAsc(id)) {
            ProductSize n = new ProductSize();
            n.setProductId(p.getId());
            n.setCode(s.getCode());
            n.setName(s.getName());
            n.setBaseCost(s.getBaseCost());
            n.setFixedPrice(s.getFixedPrice());
            n.setLength(s.getLength());
            n.setWidth(s.getWidth());
            n.setHeight(s.getHeight());
            n.setDepth(s.getDepth());
            n.setDiameter(s.getDiameter());
            n.setSortOrder(s.getSortOrder());
            n.setActive(s.isActive());
            sizes.save(n);
            sizeMap.put(s.getId(), n.getId());
        }
        for (ProductComponent pc : components.findByProductIdOrderBySortOrderAscIdAsc(id)) {
            ProductComponent n = new ProductComponent();
            n.setProductId(p.getId());
            n.setComponentType(pc.getComponentType());
            n.setName(pc.getName());
            n.setCost(pc.getCost());
            n.setSortOrder(pc.getSortOrder());
            components.save(n);
        }
        for (ProductAttribute pa : productAttributes.findByProductIdOrderBySortOrderAscIdAsc(id)) {
            ProductAttribute n = new ProductAttribute();
            n.setProductId(p.getId());
            n.setAttributeId(pa.getAttributeId());
            n.setRequired(pa.isRequired());
            n.setDefaultOptionId(pa.getDefaultOptionId());
            n.setSortOrder(pa.getSortOrder());
            pa.getOptions().forEach(o -> n.getOptions().add(new ProductAttribute.AllowedOption(o.getOptionId(), o.isActive())));
            productAttributes.save(n);
        }
        for (MaterialConsumption mc : consumptions.findByProductId(id)) {
            MaterialConsumption n = new MaterialConsumption();
            n.setProductId(p.getId());
            n.setSizeId(mc.getSizeId() == null ? null : sizeMap.get(mc.getSizeId()));
            n.setAttributeId(mc.getAttributeId());
            n.setQuantity(mc.getQuantity());
            n.setUnitCode(mc.getUnitCode());
            n.setIncludedInBase(mc.isIncludedInBase());
            n.setStandardOptionId(mc.getStandardOptionId());
            n.setNotes(mc.getNotes());
            consumptions.save(n);
        }
        for (VariantConstraint vc : constraints.findByProductId(id)) {
            VariantConstraint n = new VariantConstraint();
            n.setProductId(p.getId());
            n.setOptionAId(vc.getOptionAId());
            n.setOptionBId(vc.getOptionBId());
            n.setSizeId(vc.getSizeId() == null ? null : sizeMap.get(vc.getSizeId()));
            n.setReason(vc.getReason());
            constraints.save(n);
        }
        for (ProductImage img : images.findByProductIdOrderBySortOrderAscIdAsc(id)) {
            ProductImage n = new ProductImage();
            n.setProductId(p.getId());
            n.setFileId(img.getFileId());
            n.setMain(img.isMain());
            n.setSortOrder(img.getSortOrder());
            n.setCaption(img.getCaption());
            images.save(n);
        }
        for (SupplierProduct sp : supplierProducts.findByProductId(id)) {
            SupplierProduct n = new SupplierProduct();
            n.setSupplierId(sp.getSupplierId());
            n.setProductId(p.getId());
            n.setCost(sp.getCost());
            n.setLeadTimeDays(sp.getLeadTimeDays());
            n.setNotes(sp.getNotes());
            supplierProducts.save(n);
        }
        for (PricingRule r : rules.findByProductId(id)) {
            PricingRule n = new PricingRule();
            n.setName(r.getName());
            n.setDescription(r.getDescription());
            n.setTargetType(r.getTargetType());
            n.setOptionId(r.getOptionId());
            n.setMaterialId(r.getMaterialId());
            n.setGradeId(r.getGradeId());
            n.setProductId(p.getId());
            n.setSizeId(r.getSizeId() == null ? null : sizeMap.get(r.getSizeId()));
            n.setRuleType(r.getRuleType());
            n.setBaseType(r.getBaseType());
            n.setComponentType(r.getComponentType());
            n.setValue(r.getValue());
            n.setUnitCode(r.getUnitCode());
            n.setPriority(r.getPriority());
            n.setStackable(r.isStackable());
            n.setActive(r.isActive());
            n.setCreatedBy(CurrentUser.id());
            rules.save(n);
        }
        audit.record("PRODUCT_DUPLICATED", "PRODUCT", p.getId(), "Duplicó " + src.getBaseCode() + " como " + p.getBaseCode());
        return detail(p);
    }

    // =================================================================== apoyo

    private String generateBaseCode(Category c) {
        int n = c.getNextModelNumber();
        String code;
        do {
            code = c.getCode() + "-" + String.format("%03d", n++);
        } while (products.findByBaseCode(code).isPresent());
        c.setNextModelNumber(n);
        categories.save(c);
        return code;
    }

    private String validBaseCode(String raw, Long id) {
        String code = Codes.normalize(raw);
        if (code == null || code.length() < 2 || code.length() > 40) throw ApiException.field("baseCode", "El código debe tener entre 2 y 40 caracteres.");
        products.findByBaseCode(code).filter(x -> !x.getId().equals(id))
                .ifPresent(x -> { throw ApiException.field("baseCode", "Ya existe un producto con el código " + code + "."); });
        return code;
    }

    private void touch(Product p, String auditMsg) {
        p.setUpdatedBy(CurrentUser.id());
        products.saveAndFlush(p);
        if (auditMsg != null) audit.record("PRODUCT_UPDATED", "PRODUCT", p.getId(), auditMsg);
    }

    private Product find(Long id) {
        return products.findById(id).orElseThrow(() -> ApiException.notFound("El producto"));
    }

    private ProductDetail detail(Product p) {
        boolean costs = CurrentUser.has(Perms.COSTS_VIEW);
        Category c = categories.findById(p.getCategoryId()).orElse(null);
        List<ProductSize> productSizes = sizes.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        Map<Long, String> sizeNames = productSizes.stream().collect(Collectors.toMap(ProductSize::getId, ProductSize::getName));
        List<ProductAttributeDto> attrs = attributeDtos(p.getId());
        Map<Long, String> attrNames = attrs.stream().collect(Collectors.toMap(ProductAttributeDto::attributeId, ProductAttributeDto::attributeName));
        Map<Long, String> optionNames = new HashMap<>();
        attrs.forEach(a -> a.options().forEach(o -> optionNames.put(o.optionId(), o.name())));

        List<ConsumptionDto> cons = consumptions.findByProductId(p.getId()).stream()
                .sorted(Comparator.comparing((MaterialConsumption m) -> m.getSizeId() == null ? 0L : m.getSizeId()).thenComparing(MaterialConsumption::getAttributeId))
                .map(m -> new ConsumptionDto(m.getId(), m.getSizeId(), m.getSizeId() == null ? null : sizeNames.get(m.getSizeId()),
                        m.getAttributeId(), attrNames.get(m.getAttributeId()), m.getQuantity(), m.getUnitCode(), m.isIncludedInBase(),
                        m.getStandardOptionId(), m.getStandardOptionId() == null ? null : optionNames.get(m.getStandardOptionId()), m.getNotes()))
                .toList();
        List<ComponentDto> comps = costs ? components.findByProductIdOrderBySortOrderAscIdAsc(p.getId()).stream()
                .map(x -> new ComponentDto(x.getId(), x.getComponentType().name(), x.getName(), x.getCost())).toList() : List.of();
        List<SupplierProduct> sps = supplierProducts.findByProductId(p.getId());
        Map<Long, String> supNames = suppliers.findAllById(sps.stream().map(SupplierProduct::getSupplierId).toList()).stream()
                .collect(Collectors.toMap(Supplier::getId, Supplier::getTradeName));
        List<SupplierLinkDto> sup = sps.stream().map(sp -> new SupplierLinkDto(sp.getSupplierId(), supNames.get(sp.getSupplierId()),
                costs ? sp.getCost() : null, sp.getLeadTimeDays(), sp.getNotes())).toList();

        Map<Long, String> userNames = users.findAllById(java.util.stream.Stream.of(p.getCreatedBy(), p.getUpdatedBy()).filter(Objects::nonNull).toList())
                .stream().collect(Collectors.toMap(User::getId, User::getFullName));

        List<String> warnings = setupWarnings(p, productSizes, attrs);
        return new ProductDetail(p.getId(), p.getBaseCode(), p.getName(), p.getCategoryId(), c == null ? null : c.getName(),
                c == null ? null : c.getCode(), p.getDescription(), p.getCommercialDescription(), p.isActive(), p.getManufacturingDays(),
                p.getInternalNotes(), p.getDimensionUnit(), p.getLength(), p.getWidth(), p.getHeight(), p.getDepth(), p.getDiameter(),
                p.getSpecialDimensions(), Dimensions.forSize(p, null), p.getPricingMode().name(), p.getFixedPrice(),
                costs ? p.getBaseCost() : null, costs ? p.getMarkupStrategy() : null, costs ? p.getMarkupPercent() : null,
                costs ? p.getPackagingCost() : null, p.getPackagingMode().name(), costs ? p.getFreightCost() : null, p.getFreightMode().name(),
                costs ? p.getSpecialCost() : null, costs ? p.getSpecialCostNotes() : null,
                imageDtos(p.getId()), sizeDtos(p, productSizes), comps, attrs, cons, constraintDtos(p.getId()), sup, warnings, costs,
                p.getCreatedAt(), p.getUpdatedAt(), userNames.get(p.getCreatedBy()), userNames.get(p.getUpdatedBy()), p.getVersion());
    }

    /** Avisos de configuración incompleta para cotizar (sin revelar costos). */
    private List<String> setupWarnings(Product p, List<ProductSize> productSizes, List<ProductAttributeDto> attrs) {
        List<String> w = new ArrayList<>();
        boolean anySizeCost = productSizes.stream().anyMatch(s -> s.isActive() && s.getBaseCost() != null);
        boolean anySizePrice = productSizes.stream().anyMatch(s -> s.isActive() && s.getFixedPrice() != null);
        if (p.getPricingMode() == Product.PricingMode.COST_PLUS) {
            if (p.getBaseCost() == null && !anySizeCost) w.add("Falta capturar el costo base de fabricación.");
            if (p.getMarkupStrategy() == null && settings.entity().getMarkupStrategy() == null) {
                w.add("Falta definir la estrategia de ganancia (Configuración comercial o en el producto).");
            }
        } else if (p.getFixedPrice() == null && !anySizePrice) {
            w.add("Falta capturar el precio comercial fijo.");
        }
        if (images.findByProductIdOrderBySortOrderAscIdAsc(p.getId()).isEmpty()) w.add("El producto no tiene fotografías.");
        for (ProductAttributeDto a : attrs) {
            if (a.options().stream().noneMatch(o -> o.active() && o.optionActive())) w.add(a.attributeName() + " no tiene opciones activas.");
        }
        return w;
    }

    private List<ImageDto> imageDtos(Long productId) {
        return images.findByProductIdOrderBySortOrderAscIdAsc(productId).stream()
                .map(i -> new ImageDto(i.getId(), files.dto(i.getFileId()), i.isMain(), i.getSortOrder(), i.getCaption())).toList();
    }

    private List<SizeDto> sizeDtos(Product p, List<ProductSize> list) {
        boolean costs = CurrentUser.has(Perms.COSTS_VIEW);
        return list.stream().map(s -> new SizeDto(s.getId(), s.getCode(), s.getName(), costs ? s.getBaseCost() : null, s.getFixedPrice(),
                s.getLength(), s.getWidth(), s.getHeight(), s.getDepth(), s.getDiameter(), s.getSortOrder(), s.isActive(),
                Dimensions.forSize(p, s))).toList();
    }

    private List<ProductAttributeDto> attributeDtos(Long productId) {
        List<ProductAttribute> pas = productAttributes.findByProductIdOrderBySortOrderAscIdAsc(productId);
        Map<Long, Attribute> attrs = attributes.findAllById(pas.stream().map(ProductAttribute::getAttributeId).toList()).stream()
                .collect(Collectors.toMap(Attribute::getId, Function.identity()));
        Set<Long> optIds = pas.stream().flatMap(pa -> pa.getOptions().stream()).map(ProductAttribute.AllowedOption::getOptionId).collect(Collectors.toSet());
        Map<Long, AttributeOption> opts = options.findAllById(optIds).stream().collect(Collectors.toMap(AttributeOption::getId, Function.identity()));
        Map<Long, Material> mats = materials.findAllById(opts.values().stream().map(AttributeOption::getMaterialId).filter(Objects::nonNull).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Material::getId, Function.identity()));
        Map<Long, MaterialGrade> grs = grades.findAllById(opts.values().stream().map(AttributeOption::getMaterialGradeId).filter(Objects::nonNull).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(MaterialGrade::getId, Function.identity()));
        Map<Long, MaterialGrade> matGrades = grades.findAllById(mats.values().stream().map(Material::getGradeId).filter(Objects::nonNull).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(MaterialGrade::getId, Function.identity()));
        List<ProductAttributeDto> out = new ArrayList<>();
        for (ProductAttribute pa : pas) {
            Attribute a = attrs.get(pa.getAttributeId());
            if (a == null) continue;
            List<AllowedOptionDto> list = pa.getOptions().stream().map(ao -> {
                        AttributeOption o = opts.get(ao.getOptionId());
                        if (o == null) return null;
                        Material m = o.getMaterialId() == null ? null : mats.get(o.getMaterialId());
                        MaterialGrade g = o.getMaterialGradeId() != null ? grs.get(o.getMaterialGradeId())
                                : (m != null && m.getGradeId() != null ? matGrades.get(m.getGradeId()) : null);
                        Long imageId = o.getImageFileId() != null ? o.getImageFileId() : (m == null ? null : m.getImageFileId());
                        String color = o.getColorHex() != null ? o.getColorHex() : (m == null ? null : m.getColorHex());
                        return new AllowedOptionDto(o.getId(), o.getCode(), o.getName(), ao.isActive(), o.isActive(), color,
                                imageId == null ? null : files.dto(imageId), m == null ? null : m.getName(), g == null ? null : g.getName());
                    }).filter(Objects::nonNull)
                    .sorted(Comparator.comparing((AllowedOptionDto o) -> opts.get(o.optionId()).getSortOrder()).thenComparing(AllowedOptionDto::name))
                    .toList();
            out.add(new ProductAttributeDto(pa.getId(), a.getId(), a.getName(), a.getCode(), pa.isRequired(), pa.getDefaultOptionId(),
                    pa.getSortOrder(), a.isAffectsPrice(), a.isActive(), list));
        }
        return out;
    }

    private List<ConstraintDto> constraintDtos(Long productId) {
        List<VariantConstraint> list = constraints.findByProductId(productId);
        Set<Long> optIds = new HashSet<>();
        list.forEach(v -> { optIds.add(v.getOptionAId()); if (v.getOptionBId() != null) optIds.add(v.getOptionBId()); });
        Map<Long, String> names = options.findAllById(optIds).stream().collect(Collectors.toMap(AttributeOption::getId, AttributeOption::getName));
        Map<Long, String> sizeNames = sizes.findByProductIdOrderBySortOrderAscIdAsc(productId).stream().collect(Collectors.toMap(ProductSize::getId, ProductSize::getName));
        return list.stream().map(v -> new ConstraintDto(v.getId(), v.getOptionAId(), names.get(v.getOptionAId()), v.getOptionBId(),
                v.getOptionBId() == null ? null : names.get(v.getOptionBId()), v.getSizeId(),
                v.getSizeId() == null ? null : sizeNames.get(v.getSizeId()), v.getReason())).toList();
    }

    private static Map<String, Object> economics(Product p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("pricingMode", p.getPricingMode());
        m.put("baseCost", p.getBaseCost());
        m.put("fixedPrice", p.getFixedPrice());
        m.put("markupStrategy", p.getMarkupStrategy());
        m.put("markupPercent", p.getMarkupPercent());
        m.put("packagingCost", p.getPackagingCost());
        m.put("packagingMode", p.getPackagingMode());
        m.put("freightCost", p.getFreightCost());
        m.put("freightMode", p.getFreightMode());
        m.put("specialCost", p.getSpecialCost());
        return m;
    }

    private static boolean differs(BigDecimal a, BigDecimal b) {
        if (a == null && b == null) return false;
        if (a == null || b == null) return true;
        return a.compareTo(b) != 0;
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static void checkVersion(Long current, Long expected) {
        if (expected != null && !expected.equals(current)) {
            throw new org.springframework.orm.ObjectOptimisticLockingFailureException(Product.class, expected);
        }
    }
}
