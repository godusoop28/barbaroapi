package com.barbaro.api.support;

import com.barbaro.api.categories.CategoryRepository;
import com.barbaro.api.customers.CustomerService;
import com.barbaro.api.materials.MaterialService;
import com.barbaro.api.materials.MaterialTypeRepository;
import com.barbaro.api.pricing.PricingDtos;
import com.barbaro.api.pricing.PricingModel;
import com.barbaro.api.pricing.PricingService;
import com.barbaro.api.products.ProductDtos;
import com.barbaro.api.products.ProductService;
import com.barbaro.api.quotations.QuotationDtos;
import com.barbaro.api.quotations.QuotationService;
import com.barbaro.api.security.AuthUser;
import com.barbaro.api.settings.CompanySettingsRepository;
import com.barbaro.api.users.RoleRepository;
import com.barbaro.api.users.User;
import com.barbaro.api.users.UserRepository;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.*;

/**
 * Datos de prueba ILUSTRATIVOS (no son costos de Barbaro). Sofá SOF-001-3P de 300 cm con composición:
 * nogal $6,000 (+15 %), 11 m de tela premium a $400 (+$350/m) y carpintería $9,000 (fija);
 * flete $1,000 y embalaje $500 incluidos; incremento sobre costo 50 %.
 * Materiales 24,150 + 1,500 = 25,650 → precio 38,475.
 */
@Component
public class TestData {
    public static final String PASSWORD = "Prueba12345";

    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder encoder;
    private final CategoryRepository categories;
    private final MaterialService materials;
    private final MaterialTypeRepository types;
    private final ProductService products;
    private final PricingService pricing;
    private final CustomerService customers;
    private final QuotationService quotations;
    private final CompanySettingsRepository settings;
    private final TransactionTemplate tx;

    public Long adminId, ventasId, finanzasId, operacionesId;
    public Long productId, simpleProductId, matWood, matFabric, matCarp, customerId;

    public TestData(UserRepository users, RoleRepository roles, PasswordEncoder encoder, CategoryRepository categories,
                    MaterialService materials, MaterialTypeRepository types, ProductService products, PricingService pricing,
                    CustomerService customers, QuotationService quotations, CompanySettingsRepository settings, TransactionTemplate tx) {
        this.users = users;
        this.roles = roles;
        this.encoder = encoder;
        this.categories = categories;
        this.materials = materials;
        this.types = types;
        this.products = products;
        this.pricing = pricing;
        this.customers = customers;
        this.quotations = quotations;
        this.settings = settings;
        this.tx = tx;
    }

    public void reset() {
        SecurityContextHolder.clearContext();
        adminId = user("admin@test.local", "Administrador", "Administrador");
        ventasId = user("ventas@test.local", "Ventas", "Ventas");
        finanzasId = user("finanzas@test.local", "Finanzas", "Finanzas");
        operacionesId = user("operaciones@test.local", "Operaciones", "Operaciones");
        asAdmin();
        var s = settings.findById((short) 1).orElseThrow();
        s.setMarkupStrategy("MARKUP_ON_COST");
        s.setMarkupPercent(new BigDecimal("50"));
        s.setMaxDiscountPercent(new BigDecimal("20"));
        settings.save(s);

        Long tWood = types.findByNameIgnoreCase("Madera").orElseThrow().getId();
        Long tFab = types.findByNameIgnoreCase("Tela premium").orElseThrow().getId();
        Long tCarp = types.findByNameIgnoreCase("Carpintería").orElseThrow().getId();
        matWood = materials.create(new MaterialService.MaterialRequest("Nogal prueba", tWood, "PZA", new BigDecimal("6000"), null, null, true, null)).id();
        matFabric = materials.create(new MaterialService.MaterialRequest("Tela premium prueba", tFab, "ML", new BigDecimal("400"), null, null, true, null)).id();
        matCarp = materials.create(new MaterialService.MaterialRequest("Carpintería prueba", tCarp, "SRV", new BigDecimal("9000"), null, null, true, null)).id();
        rule("Nogal +15%", matWood, PricingModel.RuleType.PERCENTAGE, PricingModel.BaseType.MATERIAL_UNIT_PRICE, "15");
        rule("Premium $350/m", matFabric, PricingModel.RuleType.PER_UNIT, PricingModel.BaseType.CONSUMED_QUANTITY, "350");

        Long cat = categories.findByCode("SOF").orElseThrow().getId();
        productId = products.create(product("SOF-001-3P", cat, "300", true, List.of(
                new ProductDtos.MaterialItem(matWood, BigDecimal.ONE, PricingModel.Scaling.LINEAR),
                new ProductDtos.MaterialItem(matFabric, new BigDecimal("11"), PricingModel.Scaling.LINEAR),
                new ProductDtos.MaterialItem(matCarp, BigDecimal.ONE, PricingModel.Scaling.FIXED)))).id();
        Long sac = categories.findByCode("SAC").orElseThrow().getId();
        simpleProductId = products.create(product("SAC-001", sac, "80", false, List.of(
                new ProductDtos.MaterialItem(matFabric, new BigDecimal("4"), PricingModel.Scaling.LINEAR)))).id();

        customerId = customers.create(new CustomerService.CustomerRequest("Cliente", "Prueba", null, null, "3312345678",
                "cliente@prueba.local", null, null, null, null, null, null, null, null, null)).id();
        SecurityContextHolder.clearContext();
    }

    private void rule(String name, Long material, PricingModel.RuleType type, PricingModel.BaseType base, String value) {
        pricing.createRule(new PricingDtos.RuleRequest(name, null, material, null, type, base, new BigDecimal(value), null, true, null));
    }

    private static ProductDtos.ProductRequest product(String code, Long cat, String length, boolean custom, List<ProductDtos.MaterialItem> mats) {
        return new ProductDtos.ProductRequest(code, cat, true, 8, 10, com.barbaro.api.products.Product.TimeUnit.WEEKS, null, "cm",
                new BigDecimal(length), new BigDecimal("100"), new BigDecimal("80"), null, null, null, null,
                custom ? new BigDecimal("500") : null, "IN_COST", custom ? new BigDecimal("1000") : null, "IN_COST",
                custom, custom ? PricingModel.Dimension.LENGTH : null, PricingModel.AdjustmentMethod.PROPORTIONAL,
                PricingModel.ReferenceSource.MATERIALS, null, null, null, mats, null);
    }

    private Long user(String email, String name, String role) {
        return tx.execute(s -> {
            User u = new User();
            u.setEmail(email);
            u.setFullName(name);
            u.setPasswordHash(encoder.encode(PASSWORD));
            u.setRoles(new HashSet<>(Set.of(roles.findByNameIgnoreCase(role).orElseThrow())));
            return users.save(u).getId();
        });
    }

    public void asAdmin() {
        as(adminId);
    }

    public void as(Long userId) {
        tx.executeWithoutResult(s -> {
            User u = users.findWithPermissions(userId).orElseThrow();
            Set<String> perms = new HashSet<>();
            u.getRoles().forEach(r -> perms.addAll(r.getPermissions()));
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    new AuthUser(u.getId(), u.getEmail(), u.getFullName(), perms), null,
                    perms.stream().map(SimpleGrantedAuthority::new).toList()));
        });
    }

    /** Partida del caso ilustrativo: sofá de 300 cm a medida original. */
    public QuotationDtos.ItemRequest illustrativeItem(int qty, BigDecimal discountPercent) {
        return new QuotationDtos.ItemRequest(null, productId, qty, discountPercent == null ? null : "PERCENT", discountPercent, null, null);
    }

    /** Sofá con medida personalizada (largo solicitado en la unidad indicada). */
    public QuotationDtos.ItemRequest customItem(String unit, String length) {
        return new QuotationDtos.ItemRequest(null, productId, 1, null, null,
                new PricingDtos.CustomDimensionsRequest(unit, new BigDecimal(length), null, null, null), null);
    }

    public QuotationDtos.ItemRequest simpleItem() {
        return new QuotationDtos.ItemRequest(null, simpleProductId, 1, null, null, null, null);
    }

    public QuotationDtos.QuotationDetail draft(List<QuotationDtos.ItemRequest> items) {
        return quotations.create(new QuotationDtos.QuotationRequest(customerId, null, null, null, true, null, null, null, items, null));
    }
}
