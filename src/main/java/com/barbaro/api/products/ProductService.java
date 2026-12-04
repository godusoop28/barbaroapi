package com.barbaro.api.products;

import com.barbaro.api.audit.AuditService;
import com.barbaro.api.categories.Category;
import com.barbaro.api.categories.CategoryRepository;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.Codes;
import com.barbaro.api.common.Money;
import com.barbaro.api.common.PageResponse;
import com.barbaro.api.common.Pagination;
import com.barbaro.api.files.FileService;
import com.barbaro.api.files.StoredFile;
import com.barbaro.api.materials.Material;
import com.barbaro.api.materials.MaterialRepository;
import com.barbaro.api.materials.MaterialType;
import com.barbaro.api.materials.MaterialTypeRepository;
import com.barbaro.api.pricing.PricingEngine;
import com.barbaro.api.pricing.PricingModel;
import com.barbaro.api.pricing.PricingService;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import com.barbaro.api.suppliers.Supplier;
import com.barbaro.api.suppliers.SupplierProduct;
import com.barbaro.api.suppliers.SupplierProductRepository;
import com.barbaro.api.suppliers.SupplierRepository;
import com.barbaro.api.users.User;
import com.barbaro.api.users.UserRepository;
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
    private final ProductMaterialRepository composition;
    private final CategoryRepository categories;
    private final MaterialRepository materials;
    private final MaterialTypeRepository materialTypes;
    private final SupplierRepository suppliers;
    private final SupplierProductRepository supplierProducts;
    private final PricingService pricing;
    private final UserRepository users;
    private final FileService files;
    private final AuditService audit;
    private final JdbcTemplate jdbc;
    private final ProductLaborRepository laborRepo;
    private final ProductOptionRepository optionRepo;

    public ProductService(ProductRepository products, ProductImageRepository images, ProductMaterialRepository composition,
                          CategoryRepository categories, MaterialRepository materials, MaterialTypeRepository materialTypes,
                          SupplierRepository suppliers, SupplierProductRepository supplierProducts, PricingService pricing,
                          UserRepository users, FileService files, AuditService audit, JdbcTemplate jdbc,
                          ProductLaborRepository laborRepo, ProductOptionRepository optionRepo) {
        this.laborRepo = laborRepo;
        this.optionRepo = optionRepo;
        this.products = products;
        this.images = images;
        this.composition = composition;
        this.categories = categories;
        this.materials = materials;
        this.materialTypes = materialTypes;
        this.suppliers = suppliers;
        this.supplierProducts = supplierProducts;
        this.pricing = pricing;
        this.users = users;
        this.files = files;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    // =================================================================== consulta

    @Transactional(readOnly = true)
    public PageResponse<ProductListItem> list(String q, Long categoryId, Boolean active, Long materialId, Long supplierId,
                                              Integer page, Integer size, String sort) {
        var pageable = Pagination.of(page, size, sort, Set.of("baseCode", "updatedAt", "createdAt"), "baseCode,asc");
        var result = products.search(Codes.like(q), categoryId, active, materialId, supplierId, pageable);
        List<Product> list = result.getContent();
        List<Long> ids = list.stream().map(Product::getId).toList();
        Map<Long, String> catNames = categories.findAllById(list.stream().map(Product::getCategoryId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Category::getId, Category::getName));
        Map<Long, Long> mainImages = images.findByProductIdInAndMainTrue(ids).stream()
                .collect(Collectors.toMap(ProductImage::getProductId, ProductImage::getFileId, (a, b) -> a));
        Map<Long, List<ProductMaterial>> comp = composition.findByProductIdIn(ids).stream()
                .sorted(Comparator.comparingInt(ProductMaterial::getSortOrder))
                .collect(Collectors.groupingBy(ProductMaterial::getProductId));
        List<ProductListItem> items = list.stream().map(p -> {
            List<ProductMaterial> pm = comp.getOrDefault(p.getId(), List.of());
            PricingModel.PricingResult r = pricing.summary(p, pm);
            return new ProductListItem(p.getId(), p.getBaseCode(), p.getCategoryId(), catNames.get(p.getCategoryId()), p.isActive(),
                    mainImages.containsKey(p.getId()) ? files.dto(mainImages.get(p.getId())) : null, Dimensions.of(p),
                    Dimensions.manufacturingTime(p), pm.size(), p.isCustomDimensionsEnabled(), r.valid() ? r.unitPrice() : null,
                    r.valid(), p.getUpdatedAt());
        }).toList();
        return PageResponse.of(result, items);
    }

    @Transactional(readOnly = true)
    public ProductDetail get(Long id) {
        return detail(find(id));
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
        p.setBaseCode(req.baseCode() != null && !req.baseCode().isBlank() ? validBaseCode(req.baseCode(), null) : generateBaseCode(c));
        applyGeneral(p, req);
        applyEconomics(p, req);
        applyCustom(p, req);
        products.saveAndFlush(p);
        if (req.materials() != null) replaceComposition(p, req.materials());
        if (req.labor() != null) replaceLabor(p, req.labor());
        if (req.options() != null) replaceOptions(p, req.options());
        if (req.images() != null) syncImages(p, req.images());
        validateNoDuplicates(p);
        audit.record("PRODUCT_CREATED", "PRODUCT", p.getId(), "Creó el producto " + p.getBaseCode());
        return detail(p);
    }

    @Transactional
    public ProductDetail update(Long id, ProductRequest req) {
        Product p = find(id);
        checkVersion(p.getVersion(), req.version());
        Map<String, Object> beforeEco = economics(p);
        if (req.baseCode() != null && !req.baseCode().isBlank() && !Codes.normalize(req.baseCode()).equals(p.getBaseCode())) {
            // Los códigos ya emitidos en cotizaciones/pedidos se conservan en sus snapshots.
            p.setBaseCode(validBaseCode(req.baseCode(), id));
        }
        if (!p.getCategoryId().equals(req.categoryId())) {
            categories.findById(req.categoryId()).orElseThrow(() -> ApiException.field("categoryId", "La categoría no existe."));
        }
        applyGeneral(p, req);
        applyEconomics(p, req);
        applyCustom(p, req);
        p.setUpdatedBy(CurrentUser.id());
        products.saveAndFlush(p);
        String compChange = req.materials() == null ? null : replaceComposition(p, req.materials());
        String laborChange = req.labor() == null ? null : replaceLabor(p, req.labor());
        String optionsChange = req.options() == null ? null : replaceOptions(p, req.options());
        if (req.images() != null) syncImages(p, req.images());
        validateNoDuplicates(p);
        if (laborChange != null) compChange = compChange == null ? laborChange : compChange + " · " + laborChange;
        if (optionsChange != null) compChange = compChange == null ? optionsChange : compChange + " · " + optionsChange;
        Map<String, Object> afterEco = economics(p);
        if (!beforeEco.equals(afterEco)) {
            audit.record("PRODUCT_PRICE_CHANGED", "PRODUCT", id, "Cambió flete, emplaye, precio base, estrategia o costo de referencia de " + p.getBaseCode(),
                    beforeEco, afterEco);
        }
        audit.record("PRODUCT_UPDATED", "PRODUCT", id, "Modificó el producto " + p.getBaseCode() + (compChange == null ? "" : " · " + compChange));
        return detail(p);
    }

    private void applyGeneral(Product p, ProductRequest req) {
        p.setCategoryId(req.categoryId());
        if (req.active() != null && req.active() != p.isActive()) {
            if (p.getId() != null) CurrentUser.require(Perms.PRODUCTS_ARCHIVE);
            p.setActive(req.active());
        }
        Integer value = req.manufacturingTimeValue();
        Integer max = req.manufacturingTimeMax();
        if (value == null) {
            if (max != null) throw ApiException.field("manufacturingTimeValue", "Indica primero el tiempo de fabricación.");
            p.setManufacturingTimeValue(null);
            p.setManufacturingTimeMax(null);
            p.setManufacturingTimeUnit(null);
        } else {
            if (req.manufacturingTimeUnit() == null) throw ApiException.field("manufacturingTimeUnit", "Selecciona días, semanas o meses.");
            if (max != null && max < value) throw ApiException.field("manufacturingTimeMax", "El máximo no puede ser menor al tiempo indicado.");
            p.setManufacturingTimeValue(value);
            p.setManufacturingTimeMax(max != null && max.equals(value) ? null : max);
            p.setManufacturingTimeUnit(req.manufacturingTimeUnit());
        }
        p.setInternalNotes(Codes.blankToNull(req.internalNotes()));
        p.setDimensionUnit(req.dimensionUnit() == null ? "cm" : req.dimensionUnit());
        p.setLength(positiveOrNull(req.length()));
        p.setWidth(positiveOrNull(req.width()));
        p.setHeight(positiveOrNull(req.height()));
        p.setDiameter(positiveOrNull(req.diameter()));
        p.setSpecialDimensions(Codes.blankToNull(req.specialDimensions()));
    }

    /**
     * Flete, embalaje y estrategia de ganancia. Sólo PRICING_MANAGE puede modificarlos; para otros usuarios
     * los valores no enviados se conservan y los cambios se rechazan.
     */
    private void applyEconomics(Product p, ProductRequest req) {
        boolean canManage = CurrentUser.has(Perms.PRICING_MANAGE);
        String strategy = Codes.blankToNull(req.markupStrategy());
        boolean changes = !Objects.equals(strategy, p.getMarkupStrategy()) || differs(req.markupPercent(), p.getMarkupPercent())
                || differs(nz(req.packagingCost()), p.getPackagingCost()) || differs(nz(req.freightCost()), p.getFreightCost())
                || (req.packagingMode() != null && !req.packagingMode().equals(p.getPackagingMode().name()))
                || (req.freightMode() != null && !req.freightMode().equals(p.getFreightMode().name()))
                || (req.pricingMode() != null && req.pricingMode() != p.getPricingMode())
                || (req.pricingMode() != null && req.pricingMode() != PricingModel.PricingMode.COST_PLUS && differs(req.basePrice(), p.getBasePrice()))
                || (req.freightAdjustable() != null && req.freightAdjustable() != p.isFreightAdjustable())
                || (req.packagingAdjustable() != null && req.packagingAdjustable() != p.isPackagingAdjustable());
        if (!changes) return;
        if (!canManage) {
            boolean onlyNulls = strategy == null && req.markupPercent() == null && req.packagingCost() == null && req.freightCost() == null
                    && req.basePrice() == null && req.pricingMode() == null && req.freightAdjustable() == null && req.packagingAdjustable() == null;
            if (onlyNulls) return; // usuario sin acceso a costos: no envía esos campos
            throw ApiException.forbidden("No tienes permiso para modificar costos, flete, emplaye, precio base o la estrategia de ganancia.");
        }
        if ((strategy == null) != (req.markupPercent() == null)) {
            throw ApiException.field("markupPercent", "Indica la estrategia y el porcentaje juntos, o deja ambos vacíos para usar la configuración general.");
        }
        if ("MARGIN_ON_SALE".equals(strategy) && req.markupPercent().compareTo(new BigDecimal("100")) >= 0) {
            throw ApiException.field("markupPercent", "El margen sobre venta debe ser menor a 100%.");
        }
        p.setMarkupStrategy(strategy);
        p.setMarkupPercent(strategy == null ? null : req.markupPercent());
        p.setPackagingCost(nz(req.packagingCost()));
        if (req.packagingMode() != null) p.setPackagingMode(Product.ChargeMode.valueOf(req.packagingMode()));
        p.setFreightCost(nz(req.freightCost()));
        if (req.freightMode() != null) p.setFreightMode(Product.ChargeMode.valueOf(req.freightMode()));
        if (req.pricingMode() != null) {
            if (req.pricingMode() != PricingModel.PricingMode.COST_PLUS && req.basePrice() == null) {
                throw ApiException.field("basePrice", req.pricingMode() == PricingModel.PricingMode.FIXED_PRICE
                        ? "Indica el precio fijo del producto." : "Indica el precio base de la configuración predeterminada.");
            }
            p.setPricingMode(req.pricingMode());
            p.setBasePrice(req.pricingMode() == PricingModel.PricingMode.COST_PLUS ? null : req.basePrice());
        }
        if (req.freightAdjustable() != null) p.setFreightAdjustable(req.freightAdjustable());
        if (req.packagingAdjustable() != null) p.setPackagingAdjustable(req.packagingAdjustable());
    }

    private void applyCustom(Product p, ProductRequest req) {
        boolean enabled = Boolean.TRUE.equals(req.customDimensionsEnabled());
        PricingModel.AdjustmentMethod method = req.adjustmentMethod() == null ? PricingModel.AdjustmentMethod.PROPORTIONAL : req.adjustmentMethod();
        PricingModel.ReferenceSource source = req.referenceCostSource() == null ? PricingModel.ReferenceSource.MATERIALS : req.referenceCostSource();
        // El costo del proveedor es un dato de costos: sólo PRICING_MANAGE lo modifica.
        if (differs(req.supplierReferenceCost(), p.getSupplierReferenceCost())) {
            if (CurrentUser.has(Perms.PRICING_MANAGE)) {
                p.setSupplierReferenceCost(req.supplierReferenceCost());
            } else if (req.supplierReferenceCost() != null) {
                throw ApiException.forbidden("No tienes permiso para modificar el costo de referencia del proveedor.");
            }
        }
        if (enabled) {
            if (req.referenceDimension() == null) throw ApiException.field("referenceDimension", "Selecciona la dimensión de referencia (normalmente el largo).");
            BigDecimal original = new PricingModel.Dims(p.getLength(), p.getWidth(), p.getHeight(), p.getDiameter()).get(req.referenceDimension());
            if (original == null || original.signum() <= 0) {
                throw ApiException.field("referenceDimension", "Captura la medida original (" + PricingEngine.dimensionName(req.referenceDimension())
                        + ") del producto para habilitar medidas personalizadas.");
            }
            if (method == PricingModel.AdjustmentMethod.BY_COMPONENTS && source == PricingModel.ReferenceSource.SUPPLIER) {
                throw ApiException.field("adjustmentMethod", "El ajuste por componentes usa la composición de materiales; no se combina con el costo del proveedor.");
            }
            if (source == PricingModel.ReferenceSource.SUPPLIER && p.getSupplierReferenceCost() == null) {
                throw ApiException.field("supplierReferenceCost", "Indica el costo confirmado por el proveedor para la medida original.");
            }
            if (req.customMinMeasure() != null && req.customMaxMeasure() != null && req.customMaxMeasure().compareTo(req.customMinMeasure()) < 0) {
                throw ApiException.field("customMaxMeasure", "La medida máxima no puede ser menor a la mínima.");
            }
        }
        p.setCustomDimensionsEnabled(enabled);
        p.setReferenceDimension(req.referenceDimension());
        p.setAdjustmentMethod(method);
        p.setReferenceCostSource(source);
        p.setCustomMinMeasure(positiveOrNull(req.customMinMeasure()));
        p.setCustomMaxMeasure(positiveOrNull(req.customMaxMeasure()));
    }

    /** Reemplaza el checklist de materiales. Devuelve un resumen para la bitácora (o null si no cambió). */
    private String replaceComposition(Product p, List<MaterialItem> items) {
        if (items.size() > 200) throw ApiException.field("materials", "Un producto admite como máximo 200 materiales.");
        List<ProductMaterial> current = composition.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        Map<Long, ProductMaterial> byMaterial = current.stream().collect(Collectors.toMap(ProductMaterial::getMaterialId, Function.identity()));
        Map<Long, Material> mats = materials.findAllById(items.stream().map(MaterialItem::materialId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Material::getId, Function.identity()));
        Map<Long, PricingModel.CostBasis> typeBasis = materialTypes.findAll().stream()
                .collect(Collectors.toMap(MaterialType::getId, MaterialType::getCostBasis));
        Set<Long> seen = new HashSet<>();
        List<ProductMaterial> result = new ArrayList<>();
        int order = 1;
        boolean changed = items.size() != current.size();
        for (MaterialItem it : items) {
            if (!seen.add(it.materialId())) throw ApiException.field("materials", "Un material está repetido en la composición.");
            Material m = mats.get(it.materialId());
            if (m == null) throw ApiException.field("materials", "Un material seleccionado no existe.");
            PricingModel.CostBasis basis = it.costBasis() != null ? it.costBasis()
                    : typeBasis.getOrDefault(m.getMaterialTypeId(), PricingModel.CostBasis.PER_UNIT);
            BigDecimal qty = basis == PricingModel.CostBasis.PER_PRODUCT ? null : it.quantity();
            BigDecimal productCost = basis == PricingModel.CostBasis.PER_PRODUCT ? it.productCost() : null;
            if (basis == PricingModel.CostBasis.PER_UNIT && qty == null) {
                throw ApiException.field("materials", "Indica la cantidad utilizada de «" + m.getName() + "».");
            }
            ProductMaterial pm = byMaterial.get(m.getId());
            if (pm == null) {
                if (!m.isActive()) throw ApiException.field("materials", "El material «" + m.getName() + "» está inactivo.");
                pm = new ProductMaterial();
                pm.setProductId(p.getId());
                pm.setMaterialId(m.getId());
                changed = true;
            } else if (!sameAmount(pm.getQuantity(), qty) || pm.getScaling() != scaling(it) || !m.getUnitCode().equals(pm.getUnitCode())
                    || pm.getCostBasis() != basis
                    || CurrentUser.has(Perms.PRICING_MANAGE) && !sameAmount(pm.getProductCost(), productCost)) {
                changed = true;
            }
            pm.setQuantity(qty);
            pm.setCostBasis(basis);
            // El precio del carpintero es un costo: sólo PRICING_MANAGE lo modifica; para otros usuarios se conserva.
            if (CurrentUser.has(Perms.PRICING_MANAGE)) pm.setProductCost(productCost);
            else if (basis != PricingModel.CostBasis.PER_PRODUCT) pm.setProductCost(null);
            pm.setUnitCode(m.getUnitCode());
            pm.setScaling(scaling(it));
            pm.setSortOrder(order++);
            result.add(pm);
        }
        if (!changed) return null;
        for (ProductMaterial old : current) {
            if (!seen.contains(old.getMaterialId())) composition.delete(old);
        }
        composition.flush();
        composition.saveAll(result);
        composition.flush();
        return "composición de " + result.size() + (result.size() == 1 ? " material" : " materiales");
    }

    private static boolean sameAmount(BigDecimal a, BigDecimal b) {
        return a == null ? b == null : b != null && a.compareTo(b) == 0;
    }

    private static PricingModel.Scaling scaling(MaterialItem it) {
        return it.scaling() == null ? PricingModel.Scaling.LINEAR : it.scaling();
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
        p.setCategoryId(src.getCategoryId());
        p.setActive(false); // la copia inicia inactiva para revisarla antes de cotizar
        p.setManufacturingTimeValue(src.getManufacturingTimeValue());
        p.setManufacturingTimeMax(src.getManufacturingTimeMax());
        p.setManufacturingTimeUnit(src.getManufacturingTimeUnit());
        p.setInternalNotes(src.getInternalNotes());
        p.setDimensionUnit(src.getDimensionUnit());
        p.setLength(src.getLength());
        p.setWidth(src.getWidth());
        p.setHeight(src.getHeight());
        p.setDiameter(src.getDiameter());
        p.setSpecialDimensions(src.getSpecialDimensions());
        p.setMarkupStrategy(src.getMarkupStrategy());
        p.setMarkupPercent(src.getMarkupPercent());
        p.setPackagingCost(src.getPackagingCost());
        p.setPackagingMode(src.getPackagingMode());
        p.setFreightCost(src.getFreightCost());
        p.setFreightMode(src.getFreightMode());
        p.setCustomDimensionsEnabled(src.isCustomDimensionsEnabled());
        p.setReferenceDimension(src.getReferenceDimension());
        p.setAdjustmentMethod(src.getAdjustmentMethod());
        p.setReferenceCostSource(src.getReferenceCostSource());
        p.setSupplierReferenceCost(src.getSupplierReferenceCost());
        p.setCustomMinMeasure(src.getCustomMinMeasure());
        p.setCustomMaxMeasure(src.getCustomMaxMeasure());
        p.setPricingMode(src.getPricingMode());
        p.setBasePrice(src.getBasePrice());
        p.setFreightAdjustable(src.isFreightAdjustable());
        p.setPackagingAdjustable(src.isPackagingAdjustable());
        p.setCreatedBy(CurrentUser.id());
        p.setUpdatedBy(CurrentUser.id());
        products.saveAndFlush(p);
        for (ProductMaterial s : composition.findByProductIdOrderBySortOrderAscIdAsc(src.getId())) {
            ProductMaterial n = new ProductMaterial();
            n.setProductId(p.getId());
            n.setMaterialId(s.getMaterialId());
            n.setQuantity(s.getQuantity());
            n.setCostBasis(s.getCostBasis());
            n.setProductCost(s.getProductCost());
            n.setUnitCode(s.getUnitCode());
            n.setScaling(s.getScaling());
            n.setSortOrder(s.getSortOrder());
            composition.save(n);
        }
        for (ProductLabor s : laborRepo.findByProductIdOrderBySortOrderAscIdAsc(src.getId())) {
            ProductLabor n = new ProductLabor();
            n.setProductId(p.getId());
            n.setConcept(s.getConcept());
            n.setLabel(s.getLabel());
            n.setAmount(s.getAmount());
            n.setSupplierId(s.getSupplierId());
            n.setNotes(s.getNotes());
            n.setSortOrder(s.getSortOrder());
            laborRepo.save(n);
        }
        for (ProductOption s : optionRepo.findByProductIdOrderBySortOrderAscIdAsc(src.getId())) {
            ProductOption n = new ProductOption();
            n.setProductId(p.getId());
            n.setKind(s.getKind());
            n.setLabel(s.getLabel());
            n.setPricing(s.getPricing());
            n.setQuantity(s.getQuantity());
            n.setUnitCode(s.getUnitCode());
            n.setScaling(s.getScaling());
            n.setDefaultMaterialId(s.getDefaultMaterialId());
            n.setRequired(s.isRequired());
            n.setSortOrder(s.getSortOrder());
            n.setTypeIds(new HashSet<>(s.getTypeIds()));
            s.getMaterials().forEach(om -> n.getMaterials().add(new ProductOption.OptionMaterial(om.getMaterialId(), om.getProductCost(), om.getSortOrder())));
            optionRepo.save(n);
        }
        for (SupplierProduct s : supplierProducts.findByProductId(src.getId())) {
            SupplierProduct n = new SupplierProduct();
            n.setSupplierId(s.getSupplierId());
            n.setProductId(p.getId());
            n.setCost(s.getCost());
            n.setLeadTimeDays(s.getLeadTimeDays());
            n.setNotes(s.getNotes());
            supplierProducts.save(n);
        }
        audit.record("PRODUCT_DUPLICATED", "PRODUCT", p.getId(), "Duplicó el producto " + src.getBaseCode() + " como " + p.getBaseCode());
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
        List<ProductMaterial> comp = composition.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        PricingModel.PricingResult r = pricing.summary(p, comp);
        Map<Long, PricingModel.MaterialResult> amounts = r.materials().stream()
                .collect(Collectors.toMap(PricingModel.MaterialResult::materialId, Function.identity(), (a, b) -> a));
        Map<Long, Material> mats = materials.findAllById(comp.stream().map(ProductMaterial::getMaterialId).toList()).stream()
                .collect(Collectors.toMap(Material::getId, Function.identity()));
        Map<Long, String> typeNames = materialTypes.findAll().stream().collect(Collectors.toMap(MaterialType::getId, MaterialType::getName));
        List<ProductMaterialDto> matDtos = comp.stream().map(pm -> {
            Material m = mats.get(pm.getMaterialId());
            PricingModel.MaterialResult a = amounts.get(pm.getMaterialId());
            boolean pending = a == null || a.pending();
            return new ProductMaterialDto(pm.getId(), pm.getMaterialId(), m == null ? null : m.getName(), m == null ? null : m.getMaterialTypeId(),
                    m == null ? null : typeNames.get(m.getMaterialTypeId()), pm.getUnitCode(), pm.getQuantity(), pm.getScaling(),
                    m != null && m.isActive(), pm.getCostBasis(), costs ? pm.getProductCost() : null, m != null && !m.isActive() ? "INACTIVE" : pending ? "PENDING" : "CONFIRMED",
                    costs && !pending ? a.unitPrice() : null, costs && !pending ? a.amount() : null, costs && a != null ? a.ruleDescription() : null,
                    m == null || m.getImageFileId() == null ? null : files.dto(m.getImageFileId()));
        }).toList();

        List<SupplierProduct> sps = supplierProducts.findByProductId(p.getId());
        Map<Long, String> supNames = suppliers.findAllById(sps.stream().map(SupplierProduct::getSupplierId).toList()).stream()
                .collect(Collectors.toMap(Supplier::getId, Supplier::getTradeName));
        List<SupplierLinkDto> sup = sps.stream().map(sp -> new SupplierLinkDto(sp.getSupplierId(), supNames.get(sp.getSupplierId()),
                costs ? sp.getCost() : null, sp.getLeadTimeDays(), sp.getNotes())).toList();
        Map<Long, String> userNames = users.findAllById(java.util.stream.Stream.of(p.getCreatedBy(), p.getUpdatedBy()).filter(Objects::nonNull).toList())
                .stream().collect(Collectors.toMap(User::getId, User::getFullName));

        BigDecimal originalMeasure = p.getReferenceDimension() == null ? null
                : new PricingModel.Dims(p.getLength(), p.getWidth(), p.getHeight(), p.getDiameter()).get(p.getReferenceDimension());
        CustomDimensionsConfig custom = new CustomDimensionsConfig(p.isCustomDimensionsEnabled(), p.getReferenceDimension(), originalMeasure,
                p.getAdjustmentMethod(), p.getReferenceCostSource(), costs ? p.getSupplierReferenceCost() : null,
                p.getCustomMinMeasure(), p.getCustomMaxMeasure());
        PricingSummary summary = new PricingSummary(r.valid(), r.errors(), r.valid() ? r.unitPrice() : null,
                costs ? r.materialsCost() : null, costs ? r.manufacturingCost() : null, costs ? r.totalCost() : null,
                costs && r.markupStrategy() != null ? r.markupStrategy().name() : null, costs ? r.markupPercent() : null,
                costs ? r.laborCost() : null, costs ? r.optionsCost() : null, p.getPricingMode(), p.getBasePrice());
        List<String> warnings = new ArrayList<>(r.errors().stream().map(PricingModel.Issue::message).toList());
        if (images.findByProductIdOrderBySortOrderAscIdAsc(p.getId()).isEmpty()) warnings.add("El producto no tiene fotografías.");
        boolean hasLegacy = p.getLegacyBaseCost() != null || p.getLegacyFixedPrice() != null;
        boolean noConfig = comp.isEmpty() && laborRepo.findByProductIdOrderBySortOrderAscIdAsc(p.getId()).isEmpty()
                && optionRepo.findByProductIdOrderBySortOrderAscIdAsc(p.getId()).isEmpty();
        if (hasLegacy && noConfig) warnings.add("Producto anterior con costo o precio manual: completa su mano de obra, materiales y opciones.");
        LegacyReference legacy = (hasLegacy || p.getName() != null) && costs
                ? new LegacyReference(p.getName(), p.getLegacyBaseCost(), p.getLegacyFixedPrice()) : null;
        return new ProductDetail(p.getId(), p.getBaseCode(), p.getCategoryId(), c == null ? null : c.getName(),
                c == null ? null : c.getCode(), p.isActive(), p.getManufacturingTimeValue(), p.getManufacturingTimeMax(),
                p.getManufacturingTimeUnit(), Dimensions.manufacturingTime(p), p.getInternalNotes(), p.getDimensionUnit(),
                p.getLength(), p.getWidth(), p.getHeight(), p.getDiameter(), p.getSpecialDimensions(), Dimensions.of(p),
                costs ? p.getMarkupStrategy() : null, costs ? p.getMarkupPercent() : null, costs ? p.getPackagingCost() : null,
                p.getPackagingMode().name(), costs ? p.getFreightCost() : null, p.getFreightMode().name(), custom, matDtos,
                imageDtos(p.getId()), sup, summary, warnings, legacy, costs, p.getCreatedAt(), p.getUpdatedAt(),
                userNames.get(p.getCreatedBy()), userNames.get(p.getUpdatedBy()), p.getVersion(),
                laborDtos(p, costs), costs ? r.laborCost() : null, optionDtos(p, costs, typeNames), p.getPricingMode(),
                p.getBasePrice(), p.isFreightAdjustable(), p.isPackagingAdjustable());
    }

    private List<LaborDto> laborDtos(Product p, boolean costs) {
        List<ProductLabor> list = laborRepo.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        Map<Long, Supplier> sups = suppliers.findAllById(list.stream().map(ProductLabor::getSupplierId).filter(Objects::nonNull).toList())
                .stream().collect(Collectors.toMap(Supplier::getId, Function.identity()));
        return list.stream().map(l -> {
            Supplier s = l.getSupplierId() == null ? null : sups.get(l.getSupplierId());
            return new LaborDto(l.getId(), l.getConcept(), l.getLabel(), costs ? l.getAmount() : null, l.getAmount() == null,
                    l.getSupplierId(), s == null ? null : s.getTradeName(), s == null ? null : s.getServiceType(), l.getNotes());
        }).toList();
    }

    private List<OptionDto> optionDtos(Product p, boolean costs, Map<Long, String> typeNames) {
        List<ProductOption> list = optionRepo.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        Set<Long> ids = new HashSet<>();
        list.forEach(o -> {
            if (o.getDefaultMaterialId() != null) ids.add(o.getDefaultMaterialId());
            o.getMaterials().forEach(om -> ids.add(om.getMaterialId()));
        });
        Map<Long, Material> mats = materials.findAllById(ids).stream().collect(Collectors.toMap(Material::getId, Function.identity()));
        return list.stream().map(o -> {
            List<OptionMaterialDto> oms = o.getMaterials().stream().map(om -> {
                Material m = mats.get(om.getMaterialId());
                return new OptionMaterialDto(om.getMaterialId(), m == null ? null : m.getName(), m == null ? null : m.getMaterialTypeId(),
                        m == null ? null : typeNames.get(m.getMaterialTypeId()),
                        m == null || m.getImageFileId() == null ? null : files.dto(m.getImageFileId()),
                        costs ? om.getProductCost() : null,
                        o.getPricing() == PricingModel.OptionPricing.PER_PRODUCT ? om.getProductCost() == null : m != null && m.getUnitPrice() == null,
                        m != null && m.isActive());
            }).toList();
            List<Long> typeIds = o.getTypeIds().stream().sorted().toList();
            Material def = o.getDefaultMaterialId() == null ? null : mats.get(o.getDefaultMaterialId());
            return new OptionDto(o.getId(), o.getKind(), o.getLabel(), o.getPricing(), o.getQuantity(), o.getUnitCode(), o.getScaling(),
                    o.isRequired(), typeIds, typeIds.stream().map(typeNames::get).filter(Objects::nonNull).toList(),
                    o.getDefaultMaterialId(), def == null ? null : def.getName(), oms);
        }).toList();
    }

    // =================================================================== mano de obra fija, opciones y fotografías

    /**
     * Reemplaza la mano de obra fija. Los importes son costos: sólo PRICING_MANAGE los modifica; para otros usuarios
     * se conservan los vigentes (un importe distinto se rechaza).
     */
    private String replaceLabor(Product p, List<LaborItem> items) {
        boolean canManage = CurrentUser.has(Perms.PRICING_MANAGE);
        List<ProductLabor> current = laborRepo.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        Set<PricingModel.LaborConcept> unique = EnumSet.noneOf(PricingModel.LaborConcept.class);
        Set<Long> supplierIds = items.stream().map(LaborItem::supplierId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> existingSuppliers = suppliers.findAllById(supplierIds).stream().map(Supplier::getId).collect(Collectors.toSet());
        List<ProductLabor> result = new ArrayList<>();
        int order = 1;
        boolean changed = items.size() != current.size();
        for (int i = 0; i < items.size(); i++) {
            LaborItem it = items.get(i);
            if (it.concept() != PricingModel.LaborConcept.OTHER && !unique.add(it.concept())) {
                throw ApiException.field("labor", "«" + ProductLabor.defaultLabel(it.concept()) + "» está repetida; captúrala una sola vez.");
            }
            if (it.supplierId() != null && !existingSuppliers.contains(it.supplierId())) throw ApiException.field("labor", "Un proveedor de mano de obra no existe.");
            String label = it.label() == null || it.label().isBlank() ? ProductLabor.defaultLabel(it.concept()) : it.label().trim();
            ProductLabor prev = i < current.size() && current.get(i).getConcept() == it.concept() ? current.get(i) : null;
            BigDecimal amount = it.amount();
            if (!canManage) {
                BigDecimal kept = prev == null ? null : prev.getAmount();
                if (amount != null && differs(amount, kept)) throw ApiException.forbidden("No tienes permiso para modificar los importes de mano de obra.");
                amount = kept;
            }
            ProductLabor l = prev != null ? prev : new ProductLabor();
            if (prev == null || prev.getConcept() != it.concept() || !label.equals(prev.getLabel()) || differs(amount, prev.getAmount())
                    || !Objects.equals(prev.getSupplierId(), it.supplierId())) changed = true;
            l.setProductId(p.getId());
            l.setConcept(it.concept());
            l.setLabel(label);
            l.setAmount(amount);
            l.setSupplierId(it.supplierId());
            l.setNotes(Codes.blankToNull(it.notes()));
            l.setSortOrder(order++);
            result.add(l);
        }
        if (!changed) {
            laborRepo.saveAll(result);
            return null;
        }
        Set<ProductLabor> keep = Collections.newSetFromMap(new IdentityHashMap<>());
        keep.addAll(result);
        for (ProductLabor old : current) if (!keep.contains(old)) laborRepo.delete(old);
        laborRepo.flush();
        laborRepo.saveAll(result);
        laborRepo.flush();
        return "mano de obra fija (" + result.size() + (result.size() == 1 ? " concepto)" : " conceptos)");
    }

    /**
     * Reemplaza las opciones personalizables. Se actualizan por id para conservar la referencia histórica de las
     * partidas. Valida tipos, materiales compatibles, consumo y predeterminado. Los importes por mueble requieren PRICING_MANAGE.
     */
    private String replaceOptions(Product p, List<OptionItem> items) {
        boolean canManage = CurrentUser.has(Perms.PRICING_MANAGE);
        List<ProductOption> current = optionRepo.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        Map<Long, ProductOption> byId = current.stream().collect(Collectors.toMap(ProductOption::getId, Function.identity()));
        Set<Long> typeIdsAll = materialTypes.findAll().stream().map(MaterialType::getId).collect(Collectors.toSet());
        Set<Long> matIds = new HashSet<>();
        items.forEach(it -> {
            if (it.defaultMaterialId() != null) matIds.add(it.defaultMaterialId());
            if (it.materials() != null) it.materials().forEach(m -> matIds.add(m.materialId()));
        });
        Map<Long, Material> mats = materials.findAllById(matIds).stream().collect(Collectors.toMap(Material::getId, Function.identity()));
        Set<String> labels = new HashSet<>();
        List<ProductOption> result = new ArrayList<>();
        int order = 1;
        for (OptionItem it : items) {
            String label = it.label() == null || it.label().isBlank() ? PricingService.defaultOptionLabel(it.kind()) : it.label().trim();
            if (!labels.add(label.toLowerCase(Locale.ROOT))) throw ApiException.field("options", "La opción «" + label + "» está repetida; usa nombres distintos (p. ej. «Tela del asiento»).");
            ProductOption o;
            if (it.id() != null) {
                o = byId.remove(it.id());
                if (o == null) throw ApiException.field("options", "Una opción no pertenece a este producto.");
            } else {
                o = new ProductOption();
                o.setProductId(p.getId());
            }
            Set<Long> types = it.typeIds() == null ? new HashSet<>() : new HashSet<>(it.typeIds());
            for (Long t : types) if (!typeIdsAll.contains(t)) throw ApiException.field("options", label + ": un tipo de material no existe.");
            List<OptionMaterialItem> mitems = it.materials() == null ? List.of() : it.materials();
            Set<Long> seen = new HashSet<>();
            List<ProductOption.OptionMaterial> oms = new ArrayList<>();
            int mo = 1;
            for (OptionMaterialItem mi : mitems) {
                if (!seen.add(mi.materialId())) throw ApiException.field("options", label + ": un material está repetido.");
                Material m = mats.get(mi.materialId());
                if (m == null) throw ApiException.field("options", label + ": un material no existe.");
                BigDecimal cost = it.pricing() == PricingModel.OptionPricing.PER_PRODUCT ? mi.productCost() : null;
                if (!canManage && it.pricing() == PricingModel.OptionPricing.PER_PRODUCT) {
                    ProductOption.OptionMaterial prev = o.getId() == null ? null : o.material(m.getId());
                    BigDecimal kept = prev == null ? null : prev.getProductCost();
                    if (cost != null && differs(cost, kept)) throw ApiException.forbidden("No tienes permiso para modificar importes de materiales por mueble.");
                    cost = kept;
                }
                oms.add(new ProductOption.OptionMaterial(m.getId(), cost, mo++));
            }
            if (it.pricing() == PricingModel.OptionPricing.CONSUMPTION) {
                if (it.quantity() == null) throw ApiException.field("options", label + ": indica el consumo por mueble (p. ej. metros lineales de tela).");
                if (types.isEmpty() && oms.isEmpty()) throw ApiException.field("options", label + ": selecciona los tipos de material permitidos o los materiales compatibles.");
            } else if (oms.isEmpty()) {
                throw ApiException.field("options", label + ": agrega los materiales compatibles con su importe para este mueble.");
            }
            // Tipos permitidos: los indicados o, si sólo hay lista explícita, los de esos materiales (para validar duplicados).
            if (types.isEmpty()) oms.forEach(om -> types.add(mats.get(om.getMaterialId()).getMaterialTypeId()));
            Long def = it.defaultMaterialId();
            String unit = null;
            if (def != null) {
                Material dm = mats.get(def);
                if (dm == null) throw ApiException.field("options", label + ": el material predeterminado no existe.");
                boolean ok = !oms.isEmpty() ? seen.contains(def) : types.contains(dm.getMaterialTypeId());
                if (!ok) throw ApiException.field("options", label + ": el material predeterminado debe estar entre los compatibles.");
                unit = dm.getUnitCode();
            } else if (it.pricing() == PricingModel.OptionPricing.CONSUMPTION) {
                unit = types.stream().map(t -> materialTypes.findById(t).map(MaterialType::getDefaultUnit).orElse(null)).filter(Objects::nonNull).findFirst().orElse(null);
            }
            o.setKind(it.kind());
            o.setLabel(label);
            o.setPricing(it.pricing());
            o.setQuantity(it.pricing() == PricingModel.OptionPricing.CONSUMPTION ? it.quantity() : null);
            o.setUnitCode(it.pricing() == PricingModel.OptionPricing.CONSUMPTION ? unit : null);
            o.setScaling(it.scaling() == null ? PricingModel.Scaling.LINEAR : it.scaling());
            o.setDefaultMaterialId(def);
            o.setRequired(it.required() == null || it.required());
            o.setSortOrder(order++);
            o.getTypeIds().clear();
            o.getTypeIds().addAll(types);
            o.getMaterials().clear();
            o.getMaterials().addAll(oms);
            result.add(o);
        }
        optionRepo.deleteAll(byId.values());
        optionRepo.flush();
        optionRepo.saveAll(result);
        optionRepo.flush();
        return "opciones personalizables (" + result.size() + ")";
    }

    /**
     * Evita duplicar conceptos: la mano de obra fija no puede coexistir con un material fijo de carpintería/tapicería,
     * un material fijo no puede ser también opción personalizable, y el flete del producto no se registra además como mano de obra.
     */
    private void validateNoDuplicates(Product p) {
        List<ProductMaterial> comp = composition.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        List<ProductLabor> labor = laborRepo.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        List<ProductOption> opts = optionRepo.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        Map<Long, MaterialType> types = materialTypes.findAll().stream().collect(Collectors.toMap(MaterialType::getId, Function.identity()));
        Map<Long, Material> mats = materials.findAllById(comp.stream().map(ProductMaterial::getMaterialId).toList()).stream()
                .collect(Collectors.toMap(Material::getId, Function.identity()));
        Set<PricingModel.LaborConcept> concepts = labor.stream().map(ProductLabor::getConcept).collect(Collectors.toSet());
        Set<Long> optionTypes = new HashSet<>();
        Set<Long> optionMaterials = new HashSet<>();
        opts.forEach(o -> {
            optionTypes.addAll(o.getTypeIds());
            o.getMaterials().forEach(om -> optionMaterials.add(om.getMaterialId()));
        });
        for (ProductMaterial pm : comp) {
            Material m = mats.get(pm.getMaterialId());
            if (m == null) continue;
            MaterialType t = types.get(m.getMaterialTypeId());
            String code = t == null ? "" : t.getCode();
            if ("CARP".equals(code) && concepts.contains(PricingModel.LaborConcept.CARPENTRY)) {
                throw ApiException.field("labor", "La carpintería ya está como mano de obra fija; quita «" + m.getName() + "» de los materiales fijos para no cobrarla dos veces.");
            }
            if ("TAP".equals(code) && concepts.contains(PricingModel.LaborConcept.UPHOLSTERY)) {
                throw ApiException.field("labor", "La tapicería ya está como mano de obra fija; quita «" + m.getName() + "» de los materiales fijos para no cobrarla dos veces.");
            }
            if (optionMaterials.contains(m.getId()) || optionTypes.contains(m.getMaterialTypeId())) {
                throw ApiException.field("materials", "«" + m.getName() + "» es personalizable en una opción; quítalo de los materiales fijos para no sumarlo dos veces.");
            }
        }
        if (Money.isPositive(p.getFreightCost())) {
            Set<Long> sids = labor.stream().map(ProductLabor::getSupplierId).filter(Objects::nonNull).collect(Collectors.toSet());
            for (Supplier s : suppliers.findAllById(sids)) {
                if ("FREIGHT".equals(s.getServiceType()) || "PACKAGING".equals(s.getServiceType())) {
                    throw ApiException.field("labor", s.getTradeName() + " presta flete/emplaye: regístralo en «Flete y emplaye», no como mano de obra.");
                }
            }
        }
    }

    /** Sincroniza las fotografías con la lista recibida (alta, baja, orden y principal). No borra archivos aún usados. */
    private void syncImages(Product p, List<ImageItem> items) {
        List<ProductImage> current = images.findByProductIdOrderBySortOrderAscIdAsc(p.getId());
        Map<Long, ProductImage> byFile = new HashMap<>();
        current.forEach(i -> byFile.putIfAbsent(i.getFileId(), i));
        Set<Long> seen = new LinkedHashSet<>();
        for (ImageItem it : items) seen.add(it.fileId());
        Long mainId = items.stream().filter(i -> Boolean.TRUE.equals(i.main())).map(ImageItem::fileId).findFirst()
                .orElse(seen.isEmpty() ? null : seen.iterator().next());
        List<Long> removed = new ArrayList<>();
        for (ProductImage old : current) {
            if (!seen.contains(old.getFileId()) || byFile.get(old.getFileId()) != old) {
                images.delete(old);
                removed.add(old.getFileId());
            }
        }
        images.flush();
        current.stream().filter(ProductImage::isMain).forEach(i -> { if (!removed.contains(i.getFileId())) { i.setMain(false); images.saveAndFlush(i); } });
        int order = 1;
        for (Long fileId : seen) {
            ProductImage img = byFile.get(fileId);
            if (img == null || removed.contains(fileId) && !seen.contains(fileId)) {
                files.link(fileId, StoredFile.Purpose.PRODUCT_IMAGE);
                img = new ProductImage();
                img.setProductId(p.getId());
                img.setFileId(fileId);
            }
            img.setMain(fileId.equals(mainId));
            img.setSortOrder(order++);
            images.saveAndFlush(img);
        }
        for (Long fileId : removed) {
            if (seen.contains(fileId)) continue;
            Boolean stillUsed = jdbc.queryForObject("select exists(select 1 from product_images where file_id = ?)", Boolean.class, fileId);
            if (!Boolean.TRUE.equals(stillUsed)) files.unlink(fileId);
        }
    }

    private List<ImageDto> imageDtos(Long productId) {
        return images.findByProductIdOrderBySortOrderAscIdAsc(productId).stream()
                .map(i -> new ImageDto(i.getId(), files.dto(i.getFileId()), i.isMain(), i.getSortOrder(), i.getCaption())).toList();
    }

    private static Map<String, Object> economics(Product p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("markupStrategy", p.getMarkupStrategy());
        m.put("markupPercent", p.getMarkupPercent());
        m.put("packagingCost", p.getPackagingCost());
        m.put("packagingMode", p.getPackagingMode());
        m.put("freightCost", p.getFreightCost());
        m.put("freightMode", p.getFreightMode());
        m.put("supplierReferenceCost", p.getSupplierReferenceCost());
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

    private static BigDecimal positiveOrNull(BigDecimal v) {
        return v == null || v.signum() <= 0 ? null : v;
    }

    private static void checkVersion(Long current, Long expected) {
        if (expected != null && !expected.equals(current)) {
            throw new org.springframework.orm.ObjectOptimisticLockingFailureException(Product.class, expected);
        }
    }
}
