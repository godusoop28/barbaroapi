package com.barbaro.api.demo;

import com.barbaro.api.categories.Category;
import com.barbaro.api.categories.CategoryRepository;
import com.barbaro.api.config.AppProperties;
import com.barbaro.api.customers.CustomerService;
import com.barbaro.api.files.FileService;
import com.barbaro.api.files.StoredFile;
import com.barbaro.api.materials.MaterialService;
import com.barbaro.api.materials.MaterialTypeRepository;
import com.barbaro.api.orders.OrderDtos;
import com.barbaro.api.orders.OrderService;
import com.barbaro.api.payments.PaymentEnums;
import com.barbaro.api.payments.PaymentService;
import com.barbaro.api.pricing.PricingDtos;
import com.barbaro.api.pricing.PricingModel;
import com.barbaro.api.pricing.PricingService;
import com.barbaro.api.products.ProductDtos;
import com.barbaro.api.products.ProductService;
import com.barbaro.api.quotations.QuotationDtos;
import com.barbaro.api.quotations.QuotationService;
import com.barbaro.api.security.AuthUser;
import com.barbaro.api.settings.CompanySettingsRepository;
import com.barbaro.api.suppliers.SupplierService;
import com.barbaro.api.users.Role;
import com.barbaro.api.users.RoleRepository;
import com.barbaro.api.users.User;
import com.barbaro.api.users.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static com.barbaro.api.pricing.PricingModel.*;

/**
 * DATOS FICTICIOS DE DEMOSTRACIÓN — exclusivamente para los perfiles dev/demo.
 * Los precios, costos, porcentajes y consumos son ILUSTRATIVOS y NO son precios oficiales de Barbaro.
 * Clientes y proveedores son inventados. Las imágenes son generadas (no fotografías reales).
 * Nunca se ejecuta en el perfil prod.
 */
@Component
@Profile({"dev", "demo"})
@Order(10)
public class DemoDataSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
    public static final String DEV_PASSWORD = "Barbaro2026";

    private final AppProperties props;
    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder encoder;
    private final CategoryRepository categories;
    private final MaterialService materials;
    private final MaterialTypeRepository materialTypes;
    private final SupplierService suppliers;
    private final ProductService products;
    private final PricingService pricing;
    private final CustomerService customers;
    private final QuotationService quotations;
    private final OrderService orders;
    private final PaymentService payments;
    private final FileService files;
    private final CompanySettingsRepository settings;
    private final JdbcTemplate jdbc;

    private final Map<String, Long> types = new HashMap<>(), grades = new HashMap<>(), mats = new HashMap<>(), attrs = new HashMap<>(),
            opts = new HashMap<>(), sups = new HashMap<>(), prods = new HashMap<>(), sizes = new HashMap<>(), custs = new HashMap<>();

    public DemoDataSeeder(AppProperties props, UserRepository users, RoleRepository roles, PasswordEncoder encoder,
                          CategoryRepository categories, MaterialService materials, MaterialTypeRepository materialTypes,
                          SupplierService suppliers, ProductService products, PricingService pricing, CustomerService customers,
                          QuotationService quotations, OrderService orders, PaymentService payments, FileService files,
                          CompanySettingsRepository settings, JdbcTemplate jdbc) {
        this.props = props;
        this.users = users;
        this.roles = roles;
        this.encoder = encoder;
        this.categories = categories;
        this.materials = materials;
        this.materialTypes = materialTypes;
        this.suppliers = suppliers;
        this.products = products;
        this.pricing = pricing;
        this.customers = customers;
        this.quotations = quotations;
        this.orders = orders;
        this.payments = payments;
        this.files = files;
        this.settings = settings;
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!props.demo().enabled() || users.count() > 0) return;
        log.warn("Cargando DATOS DE DEMOSTRACIÓN (perfil de desarrollo). No usar en producción.");
        User admin = createUsers();
        authenticate(admin);
        try {
            seedSettings();
            seedMaterials();
            seedSuppliers();
            seedProducts();
            seedRules();
            seedCustomers();
            seedOperations();
            log.warn("Datos de demostración listos. Usuario: admin@barbaro.local / contraseña de desarrollo: {}", DEV_PASSWORD);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    // ------------------------------------------------------------------ usuarios
    private User createUsers() {
        User admin = user("admin@barbaro.local", "Administración Barbaro (demo)", "Administrador");
        user("ventas@barbaro.local", "Ventas (demo)", "Ventas");
        user("operaciones@barbaro.local", "Operaciones (demo)", "Operaciones");
        user("finanzas@barbaro.local", "Finanzas (demo)", "Finanzas");
        return users.findWithPermissions(admin.getId()).orElseThrow();
    }

    private User user(String email, String name, String role) {
        Role r = roles.findByNameIgnoreCase(role).orElseThrow();
        User u = new User();
        u.setEmail(email);
        u.setFullName(name);
        u.setPasswordHash(encoder.encode(DEV_PASSWORD));
        u.setRoles(new HashSet<>(Set.of(r)));
        return users.save(u);
    }

    private void authenticate(User u) {
        Set<String> perms = new HashSet<>();
        u.getRoles().forEach(r -> perms.addAll(r.getPermissions()));
        AuthUser principal = new AuthUser(u.getId(), u.getEmail(), u.getFullName(), perms);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, null,
                perms.stream().map(SimpleGrantedAuthority::new).toList()));
    }

    private void seedSettings() {
        var s = settings.findById((short) 1).orElseThrow();
        s.setMarkupStrategy("MARKUP_ON_COST");   // DEMO: estrategia ilustrativa, no es la política de Barbaro
        s.setMarkupPercent(new BigDecimal("50"));
        s.setPhone("33 0000 0000");
        s.setEmail("contacto@barbaro.local");
        s.setWebsite("barbaro.local");
        s.setQuotationFooterNote("Documento generado con datos de demostración. Precios ilustrativos.");
        settings.save(s);
    }

    // ------------------------------------------------------------------ materiales (precios ILUSTRATIVOS)
    private void seedMaterials() {
        material("ENC", "Encino", "Madera", "PZA", "1800", new Color(0xB89B72));
        material("NOG", "Nogal", "Madera", "PZA", "2600", new Color(0x6B4A33));
        material("LINO", "Lino natural", "Tela estándar", "ML", "380", new Color(0xD9CDBE));
        material("BOUC", "Bouclé marfil", "Tela premium", "ML", "620", new Color(0xEDE6DA));
        material("PIEL", "Piel natural coñac", "Piel", "M2", "1450", new Color(0x8A4E2B));
        material("TAPI", "Servicio de tapicería", "Tapicería", "SRV", "3500", new Color(0x9B846D));
        material("CARP", "Servicio de carpintería", "Carpintería", "SRV", "6000", new Color(0xA2674A));
        material("HERR", "Base de herrería negra", "Herrería", "PZA", "1200", new Color(0x242321));
        material("YUTE", "Tejido de yute", "Tejido", "PZA", "900", new Color(0xB79F7A));
        material("MARB", "Mármol blanco", "Piedra", "M2", "3200", new Color(0xF1EFEA));
        material("CRIS", "Cristal templado 6 mm", "Cristales", "PZA", null, new Color(0xCFE3E6)); // precio pendiente
    }

    private void material(String key, String name, String type, String unit, String price, Color color) {
        Long typeId = materialTypes.findByNameIgnoreCase(type).orElseThrow().getId();
        Long img = files.store(PlaceholderImages.swatch(color), key + ".png", StoredFile.Purpose.MATERIAL_IMAGE).id();
        var m = materials.create(new MaterialService.MaterialRequest(name, typeId, unit, price == null ? null : new BigDecimal(price),
                null, img, true, null));
        mats.put(key, m.id());
    }

    // ------------------------------------------------------------------ proveedores
    private void seedSuppliers() {
        sup("CARP", "Carpintería Los Altos (demo)", "Carpintería y estructuras de madera", "50% anticipo, 50% contra entrega", 30);
        sup("TAPI", "Tapicería Fina del Bajío (demo)", "Tapicería y costura", "40% anticipo", 15);
        sup("MARM", "Mármoles de Occidente (demo)", "Mármol y cantera", "Pago de contado", 20);
    }

    private void sup(String key, String name, String specialties, String terms, int days) {
        var s = suppliers.create(new SupplierService.SupplierRequest(name, null, "Contacto ficticio", "33 1111 0000", null, null, specialties, terms, days,
                "Proveedor ficticio para demostración", null));
        sups.put(key, s.id());
    }

    // ------------------------------------------------------------------ productos (composición ILUSTRATIVA)
    private void seedProducts() {
        Long sof = product("SOF", "SOF-001-3P", 8, 10, "220", "95", "80", null, true, "IN_COST", "1000",
                Map.of("NOG", "1", "BOUC", "11", "TAPI", "1", "CARP", "1"));
        suppliersOf(sof, "CARP", "TAPI");
        images(sof, "Sofá tres plazas", 0);

        Long sac = product("SAC", "SAC-001", 6, 8, "85", "82", "78", null, false, "IN_COST", "600",
                Map.of("ENC", "1", "LINO", "4.5", "TAPI", "1"));
        suppliersOf(sac, "CARP", "TAPI");
        images(sac, "Sillón de acento", 2);

        Long mce = product("MCE", "MCE-001", 6, null, null, null, "40", "90", false, "SEPARATE_CHARGE", "700",
                Map.of("NOG", "1", "MARB", "0.7", "CARP", "1"));
        suppliersOf(mce, "CARP", "MARM");
        images(mce, "Mesa de centro", 1);

        Long com = product("COM", "COM-001-8P", 8, 10, "220", "100", "76", null, true, "SEPARATE_CHARGE", "2500",
                Map.of("NOG", "2", "CARP", "1.5", "HERR", "1"));
        suppliersOf(com, "CARP");
        images(com, "Comedor ocho personas", 3);

        Long ban = product("BAN", "BAN-001", 4, 6, "160", "40", "45", null, true, "IN_COST", "400",
                Map.of("ENC", "1", "PIEL", "1.2", "TAPI", "1"));
        suppliersOf(ban, "CARP", "TAPI");
        images(ban, "Banca", 4);
    }

    private static final Map<String, String> DEMO_CARPENTER = Map.of("ENC", "1800", "NOG", "2600", "CARP", "1500");

    private Long product(String cat, String code, int time, Integer timeMax, String length, String width, String height, String diameter,
                         boolean custom, String freightMode, String freight, Map<String, String> composition) {
        Long catId = categories.findByCode(cat).orElseThrow().getId();
        List<ProductDtos.MaterialItem> comp = new ArrayList<>();
        // Madera y carpintería: precio del carpintero por mueble (ilustrativo); el resto, cantidad × precio.
        composition.forEach((k, q) -> {
            boolean perProduct = Set.of("ENC", "NOG", "CARP").contains(k);
            BigDecimal carpenter = perProduct ? new BigDecimal(q).multiply(new BigDecimal(DEMO_CARPENTER.get(k))) : null;
            comp.add(new ProductDtos.MaterialItem(mats.get(k), perProduct ? null : new BigDecimal(q),
                    k.equals("TAPI") || k.equals("CARP") || k.equals("HERR") ? Scaling.FIXED : Scaling.LINEAR,
                    perProduct ? com.barbaro.api.pricing.PricingModel.CostBasis.PER_PRODUCT : com.barbaro.api.pricing.PricingModel.CostBasis.PER_UNIT,
                    carpenter));
        });
        var p = products.create(new ProductDtos.ProductRequest(code, catId, true, time, timeMax, com.barbaro.api.products.Product.TimeUnit.WEEKS,
                "Producto de demostración con composición ilustrativa.", "cm", bd(length), bd(width), bd(height), bd(diameter), null,
                null, null, new BigDecimal("400"), "IN_COST", new BigDecimal(freight), freightMode,
                custom, custom ? Dimension.LENGTH : null, AdjustmentMethod.PROPORTIONAL, ReferenceSource.MATERIALS, null,
                custom ? new BigDecimal(length).multiply(new BigDecimal("0.7")) : null,
                custom ? new BigDecimal(length).multiply(new BigDecimal("1.4")) : null, comp, null));
        prods.put(cat, p.id());
        return p.id();
    }

    private void suppliersOf(Long productId, String... keys) {
        products.replaceSuppliers(productId, new ProductDtos.SuppliersRequest(Arrays.stream(keys)
                .map(k -> new ProductDtos.SupplierItem(sups.get(k), null, 30, null)).toList()));
    }

    private void images(Long productId, String title, int variant) {
        var detail = products.get(productId);
        for (int i = 0; i < 2; i++) {
            Long f = files.store(PlaceholderImages.product(title, detail.baseCode(), variant + i), detail.baseCode() + "-" + i + ".png", StoredFile.Purpose.PRODUCT_IMAGE).id();
            products.addImage(productId, new ProductDtos.ImageRequest(f, i == 0, i == 0 ? "Vista principal (ilustrativa)" : "Vista alterna (ilustrativa)"));
        }
    }

    // ------------------------------------------------------------------ reglas de precio por material (ilustrativas)
    private void seedRules() {
        rule("Nogal — +15% sobre su precio (demo)", "NOG", RuleType.PERCENTAGE, BaseType.MATERIAL_UNIT_PRICE, "15", null);
        rule("Bouclé — +$80 por metro (demo)", "BOUC", RuleType.PER_UNIT, BaseType.CONSUMED_QUANTITY, "80", null);
        rule("Piel — precio autorizado por m² (demo)", "PIEL", RuleType.UNIT_PRICE, BaseType.NONE, "1600", null);
        rule("Encino — sin incremento (demo)", "ENC", RuleType.NO_CHANGE, BaseType.NONE, "0", null);
    }

    private void rule(String name, String material, RuleType type, BaseType base, String value, String reference) {
        pricing.createRule(new PricingDtos.RuleRequest(name, "Regla ilustrativa de demostración; no es una regla comercial de Barbaro.",
                mats.get(material), null, type, base, new BigDecimal(value), bd(reference), true, null));
    }

    // ------------------------------------------------------------------ clientes (ficticios)
    private void seedCustomers() {
        String[][] data = {
                {"Lucía", "Herrera Campos", "", "33 1200 0001", "lucia.herrera@ejemplo.com", "Zapopan", "Jalisco"},
                {"Ricardo", "Salas Ortiz", "", "33 1200 0002", "ricardo.salas@ejemplo.com", "Guadalajara", "Jalisco"},
                {"Valeria", "Montes Rivas", "Estudio Montes", "55 1200 0003", "valeria@estudiomontes.ejemplo", "Ciudad de México", "CDMX"},
                {"Andrés", "Prieto Luna", "", "81 1200 0004", "andres.prieto@ejemplo.com", "Monterrey", "Nuevo León"},
                {"Camila", "Duarte Ibarra", "", "33 1200 0005", "camila.duarte@ejemplo.com", "Tlaquepaque", "Jalisco"},
                {"Mateo", "Robles Vega", "Casa Robles", "33 1200 0006", "mateo@casarobles.ejemplo", "Zapopan", "Jalisco"}};
        int i = 0;
        for (String[] d : data) {
            var c = customers.create(new CustomerService.CustomerRequest(d[0], d[1], d[2].isEmpty() ? null : d[2], null, d[3], d[4],
                    "Calle Ficticia " + (100 + i), d[5], d[6], "44" + String.format("%03d", 100 + i), null, null, null, "Cliente ficticio de demostración", null));
            custs.put("C" + (i++), c.id());
        }
    }

    // ------------------------------------------------------------------ cotizaciones, pedidos y pagos
    private void seedOperations() {
        LocalDate today = LocalDate.now();
        Object[][] plan = {{"C0", 3, "CONVERTED"}, {"C1", 2, "CONVERTED"}, {"C2", 2, "REJECTED"}, {"C3", 1, "CONVERTED"},
                {"C4", 1, "SENT"}, {"C5", 0, "DRAFT"}};
        int n = 0;
        for (Object[] p : plan) {
            var q = quotations.create(new QuotationDtos.QuotationRequest(custs.get((String) p[0]), today.plusDays(20), null,
                    n % 3 == 0 ? "Entrega en planta baja (demo)." : null, n % 2 == 0, null, null, null, itemsFor(n), null));
            String target = (String) p[2];
            int monthsAgo = (int) p[1];
            switch (target) {
                case "SENT" -> {
                    quotations.issue(q.id());
                    quotations.changeStatus(q.id(), new QuotationDtos.StatusRequest("SENT", null));
                }
                case "REJECTED" -> {
                    quotations.issue(q.id());
                    quotations.changeStatus(q.id(), new QuotationDtos.StatusRequest("REJECTED", "El cliente pospuso el proyecto (demo)."));
                }
                case "CONVERTED" -> {
                    var res = quotations.convertToOrder(q.id());
                    seedOrder(res.orderId(), n, today.minusMonths(monthsAgo));
                }
                default -> {}
            }
            backdate(q.id(), today.minusMonths(monthsAgo).minusDays(n % 5), target);
            n++;
        }
    }

    private List<QuotationDtos.ItemRequest> itemsFor(int n) {
        return switch (n % 3) {
            case 0 -> List.of(item("SOF", 1, null), item("MCE", 1, null));
            case 1 -> List.of(item("SOF", 1, new PricingDtos.CustomDimensionsRequest("m", new BigDecimal("2.70"), null, null, null)),
                    item("SAC", 2, null));
            default -> List.of(item("COM", 1, null), item("BAN", 2, new PricingDtos.CustomDimensionsRequest("cm", new BigDecimal("140"), null, null, null)));
        };
    }

    private QuotationDtos.ItemRequest item(String cat, int qty, PricingDtos.CustomDimensionsRequest custom) {
        return new QuotationDtos.ItemRequest(null, prods.get(cat), qty, null, null, custom, null);
    }

    private void seedOrder(Long orderId, int n, LocalDate base) {
        var order = orders.get(orderId);
        BigDecimal total = order.total();
        BigDecimal advance = order.advanceRequired();
        String[] statuses = {"DELIVERED", "DELIVERED", "", "IN_PRODUCTION", "", "READY_FOR_DELIVERY", "IN_PRODUCTION", "CONFIRMED", "", "", "PENDING"};
        String finalStatus = n < statuses.length ? statuses[n] : "CONFIRMED";
        // Cobros del cliente
        if (!finalStatus.equals("PENDING")) {
            pay(orderId, base.plusDays(2), advance.multiply(new BigDecimal(n % 2 == 0 ? "1" : "0.5")).setScale(2, java.math.RoundingMode.HALF_UP), PaymentEnums.Method.TRANSFER);
            if (n % 2 == 1) pay(orderId, base.plusDays(9), advance.subtract(advance.multiply(new BigDecimal("0.5")).setScale(2, java.math.RoundingMode.HALF_UP)), PaymentEnums.Method.CARD);
            if (finalStatus.equals("DELIVERED")) {
                BigDecimal paid = orders.get(orderId).totalPaid();
                pay(orderId, base.plusDays(40), total.subtract(paid), PaymentEnums.Method.TRANSFER);
            }
        }
        // Proveedores
        if (!finalStatus.equals("PENDING")) {
            BigDecimal cost = order.estimatedCost() == null || order.estimatedCost().signum() == 0 ? total.multiply(new BigDecimal("0.45")) : order.estimatedCost();
            BigDecimal carp = cost.multiply(new BigDecimal("0.6")).setScale(2, java.math.RoundingMode.HALF_UP);
            BigDecimal tapi = cost.subtract(carp).setScale(2, java.math.RoundingMode.HALF_UP);
            var a1 = orders.createAssignment(orderId, new OrderDtos.AssignmentRequest(sups.get("CARP"), "Fabricación de estructuras y carpintería (demo)", carp,
                    carp.multiply(new BigDecimal("0.5")).setScale(2, java.math.RoundingMode.HALF_UP), base.plusDays(30), "50% anticipo", "IN_PROGRESS", null, null));
            var a2 = orders.createAssignment(orderId, new OrderDtos.AssignmentRequest(sups.get(n % 2 == 0 ? "MARM" : "TAPI"), "Materiales y acabados (demo)", tapi,
                    BigDecimal.ZERO, base.plusDays(25), null, "PENDING", null, null));
            supplierPay(orderId, a1.id(), base.plusDays(3), a1.advanceRequired());
            if (finalStatus.equals("DELIVERED")) {
                supplierPay(orderId, a1.id(), base.plusDays(35), carp.subtract(a1.advanceRequired()));
                supplierPay(orderId, a2.id(), base.plusDays(30), tapi);
            }
        }
        // Estados operativos
        List<String> path = switch (finalStatus) {
            case "DELIVERED" -> List.of("CONFIRMED", "IN_PRODUCTION", "READY_FOR_DELIVERY", "DELIVERED");
            case "READY_FOR_DELIVERY" -> List.of("CONFIRMED", "IN_PRODUCTION", "READY_FOR_DELIVERY");
            case "IN_PRODUCTION" -> List.of("CONFIRMED", "IN_PRODUCTION");
            case "CONFIRMED" -> List.of("CONFIRMED");
            default -> List.of();
        };
        for (String s : path) orders.changeStatus(orderId, new OrderDtos.OrderStatusRequest(s, null));
        orders.update(orderId, new OrderDtos.OrderUpdateRequest(base.plusDays(50), null, null, null));
        jdbc.update("update orders set created_at = ?, confirmed_at = case when confirmed_at is null then null else cast(? as timestamptz) end where id = ?",
                java.sql.Timestamp.valueOf(base.atTime(12, 0)), java.sql.Timestamp.valueOf(base.plusDays(2).atTime(12, 0)), orderId);
    }

    private void pay(Long orderId, LocalDate date, BigDecimal amount, PaymentEnums.Method method) {
        if (amount.signum() <= 0) return;
        LocalDate d = date.isAfter(LocalDate.now()) ? LocalDate.now() : date;
        payments.registerCustomerPayment(orderId, new PaymentService.PaymentRequest(d, amount, method, "REF-DEMO", null, "Movimiento de demostración", null, null));
    }

    private void supplierPay(Long orderId, Long assignmentId, LocalDate date, BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) return;
        LocalDate d = date.isAfter(LocalDate.now()) ? LocalDate.now() : date;
        payments.registerSupplierPayment(orderId, new PaymentService.PaymentRequest(d, amount, PaymentEnums.Method.TRANSFER, "SPEI-DEMO", null,
                "Pago de demostración", assignmentId, null));
    }

    private void backdate(Long quotationId, LocalDate date, String status) {
        boolean active = status.equals("SENT") || status.equals("ISSUED") || status.equals("ACCEPTED") || status.equals("DRAFT");
        LocalDate valid = active ? LocalDate.now().plusDays(15) : date.plusDays(15);
        jdbc.update("""
                update quotations set quote_date = ?, valid_until = ?, created_at = ?,
                    issued_at = case when issued_at is null then null else cast(? as timestamptz) end,
                    sent_at = case when sent_at is null then null else cast(? as timestamptz) end,
                    accepted_at = case when accepted_at is null then null else cast(? as timestamptz) end
                where id = ?""", date, valid, java.sql.Timestamp.valueOf(date.atTime(10, 0)), java.sql.Timestamp.valueOf(date.atTime(11, 0)),
                java.sql.Timestamp.valueOf(date.plusDays(1).atTime(11, 0)), java.sql.Timestamp.valueOf(date.plusDays(3).atTime(11, 0)), quotationId);
    }

    private static BigDecimal bd(String v) {
        return v == null ? null : new BigDecimal(v);
    }
}
