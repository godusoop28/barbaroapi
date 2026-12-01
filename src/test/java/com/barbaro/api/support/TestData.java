package com.barbaro.api.support;

import com.barbaro.api.attributes.AttributeService;
import com.barbaro.api.categories.CategoryRepository;
import com.barbaro.api.customers.CustomerService;
import com.barbaro.api.materials.MaterialService;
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
 * Datos de prueba ILUSTRATIVOS (reproducen el caso del documento: sofá 3 plazas, costo $20,000,
 * nogal +15 %, tela premium +$350/m × 11 m, flete $1,000 y embalaje $500 incluidos, incremento 50 %).
 */
@Component
public class TestData {
    public static final String PASSWORD = "Prueba12345";

    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder encoder;
    private final CategoryRepository categories;
    private final MaterialService materials;
    private final AttributeService attributes;
    private final ProductService products;
    private final PricingService pricing;
    private final CustomerService customers;
    private final QuotationService quotations;
    private final CompanySettingsRepository settings;
    private final TransactionTemplate tx;

    public Long adminId, ventasId, finanzasId, operacionesId;
    public Long productId, size3p, size2p, attrWood, attrFabric, optEncino, optNogal, optStd, optPremium, matStd, customerId;

    public TestData(UserRepository users, RoleRepository roles, PasswordEncoder encoder, CategoryRepository categories,
                    MaterialService materials, AttributeService attributes, ProductService products, PricingService pricing,
                    CustomerService customers, QuotationService quotations, CompanySettingsRepository settings, TransactionTemplate tx) {
        this.users = users;
        this.roles = roles;
        this.encoder = encoder;
        this.categories = categories;
        this.materials = materials;
        this.attributes = attributes;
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

        Long tWood = materials.createType(new MaterialService.TypeRequest("Madera", "MAD", "UND", null, 1, true, null)).id();
        Long tFab = materials.createType(new MaterialService.TypeRequest("Tapicería", "TAP", "ML", null, 2, true, null)).id();
        Long gPre = materials.createGrade(tFab, new MaterialService.GradeRequest("Premium", "PRE", null, 2, true, null)).id();
        matStd = materials.create(new MaterialService.MaterialRequest("TEL-STD", "Tela estándar", tFab, null, null, null, null, "ML",
                new BigDecimal("400"), null, null, null)).id();
        attrWood = attributes.create(new AttributeService.AttributeRequest("Madera", "MAD", null, tWood, true, true, 1, null)).id();
        attrFabric = attributes.create(new AttributeService.AttributeRequest("Tapicería", "TAP", null, tFab, true, true, 2, null)).id();
        optEncino = attributes.createOption(attrWood, new AttributeService.OptionRequest("Encino", "ENC", null, null, null, null, 1, true, null)).id();
        optNogal = attributes.createOption(attrWood, new AttributeService.OptionRequest("Nogal", "NOG", null, null, null, null, 2, true, null)).id();
        optStd = attributes.createOption(attrFabric, new AttributeService.OptionRequest("Estándar", "STD", matStd, null, null, null, 1, true, null)).id();
        optPremium = attributes.createOption(attrFabric, new AttributeService.OptionRequest("Premium", "PRE", null, gPre, null, null, 2, true, null)).id();

        Long cat = categories.findByCode("SOF").orElseThrow().getId();
        productId = products.create(new ProductDtos.ProductRequest("Sofá Prueba", null, cat, "Sofá de prueba", null, 30, null, "cm",
                null, null, null, null, null, null, "COST_PLUS", new BigDecimal("20000"), null, null, null,
                new BigDecimal("500"), "IN_COST", new BigDecimal("1000"), "IN_COST", BigDecimal.ZERO, null, null)).id();
        var d = products.replaceSizes(productId, new ProductDtos.SizesRequest(List.of(
                new ProductDtos.SizeItem(null, "2P", "Dos plazas", new BigDecimal("16000"), null, null, null, null, null, null, true),
                new ProductDtos.SizeItem(null, "3P", "Tres plazas", new BigDecimal("20000"), null, null, null, null, null, null, true))));
        size2p = d.sizes().get(0).id();
        size3p = d.sizes().get(1).id();
        products.replaceAttributes(productId, new ProductDtos.AttributesRequest(List.of(
                new ProductDtos.AttributeItem(attrWood, true, optEncino, List.of(new ProductDtos.AllowedOptionItem(optEncino, true), new ProductDtos.AllowedOptionItem(optNogal, true))),
                new ProductDtos.AttributeItem(attrFabric, true, optStd, List.of(new ProductDtos.AllowedOptionItem(optStd, true), new ProductDtos.AllowedOptionItem(optPremium, true))))));
        products.replaceConsumptions(productId, new ProductDtos.ConsumptionsRequest(List.of(
                new ProductDtos.ConsumptionItem(size3p, attrFabric, new BigDecimal("11"), "ML", true, optStd, null),
                new ProductDtos.ConsumptionItem(size2p, attrFabric, new BigDecimal("8"), "ML", true, optStd, null))));
        rule("Encino", PricingModel.TargetType.OPTION, optEncino, null, PricingModel.RuleType.NO_CHANGE, null, "0", null);
        rule("Nogal +15%", PricingModel.TargetType.OPTION, optNogal, null, PricingModel.RuleType.PERCENTAGE, PricingModel.BaseType.BASE_COST, "15", null);
        rule("Premium $350/m", PricingModel.TargetType.GRADE, null, gPre, PricingModel.RuleType.PER_UNIT, null, "350", "ML");

        customerId = customers.create(new CustomerService.CustomerRequest("Cliente", "Prueba", null, null, "3312345678", null,
                "cliente@prueba.local", null, null, null, null, null, null, null, null, null)).id();
        SecurityContextHolder.clearContext();
    }

    private void rule(String name, PricingModel.TargetType tt, Long option, Long grade, PricingModel.RuleType type,
                      PricingModel.BaseType base, String value, String unit) {
        pricing.createRule(new PricingDtos.RuleRequest(name, null, tt, option, null, grade, null, null, type, base, null,
                new BigDecimal(value), unit, 100, false, true, null));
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

    /** Partida del caso ilustrativo: 3 plazas, nogal, premium. */
    public QuotationDtos.ItemRequest illustrativeItem(int qty, BigDecimal discountPercent) {
        return new QuotationDtos.ItemRequest(null, productId, size3p, List.of(
                new PricingDtos.SelectionRequest(attrWood, optNogal), new PricingDtos.SelectionRequest(attrFabric, optPremium)),
                qty, discountPercent == null ? null : "PERCENT", discountPercent, null);
    }

    public QuotationDtos.ItemRequest simpleItem() {
        return new QuotationDtos.ItemRequest(null, productId, size2p, List.of(
                new PricingDtos.SelectionRequest(attrWood, optEncino), new PricingDtos.SelectionRequest(attrFabric, optStd)), 1, null, null, null);
    }

    public QuotationDtos.QuotationDetail draft(List<QuotationDtos.ItemRequest> items) {
        return quotations.create(new QuotationDtos.QuotationRequest(customerId, null, null, null, null, null, null, null, null, null, items, null));
    }
}
