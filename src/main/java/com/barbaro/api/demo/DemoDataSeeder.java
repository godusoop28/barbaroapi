package com.barbaro.api.demo;

import com.barbaro.api.attributes.AttributeService;
import com.barbaro.api.categories.Category;
import com.barbaro.api.categories.CategoryRepository;
import com.barbaro.api.config.AppProperties;
import com.barbaro.api.customers.CustomerService;
import com.barbaro.api.files.FileService;
import com.barbaro.api.files.StoredFile;
import com.barbaro.api.materials.MaterialService;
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
 * Los precios, costos, porcentajes y consumos son ILUSTRATIVOS y NO son precios oficiales de BÁRBARO.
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
    private final AttributeService attributes;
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
                          CategoryRepository categories, MaterialService materials, AttributeService attributes,
                          SupplierService suppliers, ProductService products, PricingService pricing, CustomerService customers,
                          QuotationService quotations, OrderService orders, PaymentService payments, FileService files,
                          CompanySettingsRepository settings, JdbcTemplate jdbc) {
        this.props = props;
        this.users = users;
        this.roles = roles;
        this.encoder = encoder;
        this.categories = categories;
        this.materials = materials;
        this.attributes = attributes;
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
            seedAttributes();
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
        User admin = user("admin@barbaro.local", "Administración BÁRBARO (demo)", "Administrador");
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
        s.setMarkupStrategy("MARKUP_ON_COST");   // DEMO: estrategia ilustrativa
        s.setMarkupPercent(new BigDecimal("50"));
        s.setPhone("33 0000 0000");
        s.setEmail("contacto@barbaro.local");
        s.setWebsite("barbaro.local");
        s.setQuotationFooterNote("Documento generado con datos de demostración. Precios ilustrativos.");
        settings.save(s);
    }

    // ------------------------------------------------------------------ materiales
    private void seedMaterials() {
        type("Madera", "MAD", "UND", 1);
        type("Tapicería", "TAP", "ML", 2);
        type("Tejidos", "TEJ", "M2", 3);
        type("Herrería", "HER", "KG", 4);
        type("Mármol", "MAR", "M2", 5);
        type("Cantera", "CAN", "M2", 6);
        type("Mosaico", "MOS", "M2", 7);
        type("Acabados", "ACA", "UND", 8);
        grade("TAP", "Estándar", "EST", 1);
        grade("TAP", "Premium", "PRE", 2);
        grade("TAP", "Piel", "PIE", 3);
        grade("TAP", "Exterior", "EXT", 4);
        material("MAD-ENC", "Encino", "MAD", null, "UND", "0", new Color(0xB89B72));
        material("MAD-NOG", "Nogal", "MAD", null, "UND", "0", new Color(0x6B4A33));
        material("MAD-ROS", "Rosa morada", "MAD", null, "UND", "0", new Color(0x8C5A4A));
        material("MAD-CED", "Cedro", "MAD", null, "UND", "0", new Color(0xA2674A));
        material("TEL-EST-01", "Tela lino natural", "TAP", "EST", "ML", "380", new Color(0xD9CDBE));
        material("TEL-PRE-01", "Bouclé marfil", "TAP", "PRE", "ML", "620", new Color(0xEDE6DA));
        material("TEL-PRE-02", "Terciopelo olivo", "TAP", "PRE", "ML", "650", new Color(0x6E6B4B));
        material("PIE-01", "Piel natural coñac", "TAP", "PIE", "ML", "1450", new Color(0x8A4E2B));
        material("TEL-EXT-01", "Tela exterior arena", "TAP", "EXT", "ML", "540", new Color(0xCDBFA8));
        material("MAR-BLA", "Mármol blanco", "MAR", null, "M2", "3200", new Color(0xF1EFEA));
        material("MAR-NEG", "Mármol negro", "MAR", null, "M2", "3800", new Color(0x2B2A28));
        material("CAN-ROS", "Cantera rosa", "CAN", null, "M2", "1800", new Color(0xC9A08A));
        material("HER-NEG", "Herrería negra mate", "HER", null, "KG", "95", new Color(0x242321));
        material("TEJ-YUT", "Tejido de yute", "TEJ", null, "M2", "420", new Color(0xB79F7A));
    }

    private void type(String name, String code, String unit, int order) {
        var t = materials.createType(new MaterialService.TypeRequest(name, code, unit, null, order, true, null));
        types.put(code, t.id());
    }

    private void grade(String type, String name, String code, int order) {
        var g = materials.createGrade(types.get(type), new MaterialService.GradeRequest(name, code, null, order, true, null));
        grades.put(code, g.id());
    }

    private void material(String code, String name, String type, String grade, String unit, String price, Color color) {
        Long img = files.store(PlaceholderImages.swatch(color), code + ".png", StoredFile.Purpose.MATERIAL_IMAGE).id();
        var m = materials.create(new MaterialService.MaterialRequest(code, name, types.get(type), grade == null ? null : grades.get(grade),
                "Material de demostración", img, String.format("#%06X", color.getRGB() & 0xFFFFFF), unit, new BigDecimal(price), null, null, null));
        mats.put(code, m.id());
    }

    // ------------------------------------------------------------------ características
    private void seedAttributes() {
        attr("Madera", "MAD", "MAD", true, 1);
        opt("MAD", "Encino", "ENC", "MAD-ENC", null);
        opt("MAD", "Nogal", "NOG", "MAD-NOG", null);
        opt("MAD", "Rosa morada", "ROS", "MAD-ROS", null);
        opt("MAD", "Cedro", "CED", "MAD-CED", null);
        attr("Tapicería", "TAP", "TAP", true, 2);
        opt("TAP", "Estándar", "EST", "TEL-EST-01", null);
        opt("TAP", "Premium", "PRE", null, "PRE");
        opt("TAP", "Piel", "PIE", null, "PIE");
        opt("TAP", "Exterior", "EXT", null, "EXT");
        opt("TAP", "Terciopelo olivo", "TOL", "TEL-PRE-02", null);
        attr("Acabado", "ACA", null, true, 3);
        opt("ACA", "Natural", "NAT", null, null);
        opt("ACA", "Nogal oscuro", "OSC", null, null);
        opt("ACA", "Blanco mate", "BLM", null, null);
        attr("Cubierta", "CUB", "MAR", true, 4);
        opt("CUB", "Mármol blanco", "MBL", "MAR-BLA", null);
        opt("CUB", "Mármol negro", "MNE", "MAR-NEG", null);
        attrNoType("Forma", "FOR", false, 5);
        opt("FOR", "Redonda", "RED", null, null);
        opt("FOR", "Ovalada", "OVA", null, null);
        opt("FOR", "Orgánica", "ORG", null, null);
    }

    private void attr(String name, String code, String materialType, boolean affects, int order) {
        var a = attributes.create(new AttributeService.AttributeRequest(name, code, null, materialType == null ? null : types.get(materialType), affects, true, order, null));
        attrs.put(code, a.id());
    }

    private void attrNoType(String name, String code, boolean affects, int order) {
        attr(name, code, null, affects, order);
    }

    private void opt(String attr, String name, String code, String material, String grade) {
        var o = attributes.createOption(attrs.get(attr), new AttributeService.OptionRequest(name, code, material == null ? null : mats.get(material),
                grade == null ? null : grades.get(grade), null, null, null, true, null));
        opts.put(attr + ":" + code, o.id());
    }

    // ------------------------------------------------------------------ proveedores
    private void seedSuppliers() {
        sup("CARP", "Carpintería Los Altos (demo)", "Carpintería y estructuras de madera", "50% anticipo, 50% contra entrega", 30);
        sup("TAPI", "Tapicería Fina del Bajío (demo)", "Tapicería y costura", "40% anticipo", 15);
        sup("MARM", "Mármoles de Occidente (demo)", "Mármol y cantera", "Pago de contado", 20);
        sup("HERR", "Herrería Artesanal (demo)", "Herrería y estructuras metálicas", "50% anticipo", 25);
    }

    private void sup(String key, String name, String specialties, String terms, int days) {
        var s = suppliers.create(new SupplierService.SupplierRequest(name, null, "Contacto ficticio", "33 1111 0000", null, null, specialties, terms, days,
                "Proveedor ficticio para demostración", null));
        sups.put(key, s.id());
    }

    // ------------------------------------------------------------------ productos
    private void seedProducts() {
        // Sofá con tamaños, consumos por tamaño y componentes de costo
        Long sof = product("SOF", "Sofá Alba", "Sofá de líneas suaves con estructura de madera sólida y cojines desmontables.",
                "COST_PLUS", "20000", null, "500", "IN_COST", "1000", "IN_COST", 45, 0, "220", null, "80", "95", null);
        sizes(sof, "SOF", List.of(size("2P", "Dos plazas", "16000", null, "180", "80", "95"), size("3P", "Tres plazas", "20000", null, "220", "80", "95"),
                size("MOD", "Modular", "28000", null, "300", "80", "160")));
        products.replaceComponents(sof, new ProductDtos.ComponentsRequest(List.of(new ProductDtos.ComponentItem("WOOD", "Estructura de madera", new BigDecimal("6000")),
                new ProductDtos.ComponentItem("UPHOLSTERY", "Tapicería estándar", new BigDecimal("5000")), new ProductDtos.ComponentItem("LABOR", "Mano de obra", new BigDecimal("9000")))));
        assign(sof, List.of(a("MAD", "ENC", "ENC", "NOG", "ROS", "CED"), a("TAP", "EST", "EST", "PRE", "PIE", "EXT", "TOL"), a("ACA", "NAT", "NAT", "OSC", "BLM")));
        consumption(sof, "TAP", Map.of("SOF:2P", "8", "SOF:3P", "11", "SOF:MOD", "15"), "ML", "EST");
        products.replaceConstraints(sof, new ProductDtos.ConstraintsRequest(List.of(new ProductDtos.ConstraintItem(opts.get("TAP:EXT"), null, sizes.get("SOF:MOD"),
                "La tela de exterior no está disponible para la versión modular (regla de demostración)."))));
        suppliersOf(sof, "CARP", "TAPI");
        images(sof, "Sofá Alba", 0);

        Long sac = product("SAC", "Sillón Luna", "Sillón de acento envolvente.", "COST_PLUS", "9500", null, "300", "IN_COST", "600", "IN_COST", 30, 2, "85", null, "78", "82", null);
        assign(sac, List.of(a("MAD", "ENC", "ENC", "NOG", "CED"), a("TAP", "EST", "EST", "PRE", "PIE")));
        consumption(sac, "TAP", Map.of("", "4.5"), "ML", "EST");
        suppliersOf(sac, "CARP", "TAPI");
        images(sac, "Sillón Luna", 2);

        Long mce = product("MCE", "Mesa de centro Duna", "Mesa de centro con base de madera y cubierta de piedra natural.", "COST_PLUS", "12000", null, "400", "IN_COST", "700", "IN_COST", 35, 1, null, null, "40", null, "90");
        sizes(mce, "MCE", List.of(size("90", "Ø 90 cm", "12000", null, null, "40", null, "90"), size("120", "Ø 120 cm", "15500", null, null, "40", null, "120")));
        products.replaceComponents(mce, new ProductDtos.ComponentsRequest(List.of(new ProductDtos.ComponentItem("WOOD", "Base", new BigDecimal("4500")),
                new ProductDtos.ComponentItem("STONE", "Cubierta mármol blanco", new BigDecimal("3800")), new ProductDtos.ComponentItem("LABOR", "Mano de obra", new BigDecimal("3700")))));
        assign(mce, List.of(a("MAD", "NOG", "ENC", "NOG"), a("CUB", "MBL", "MBL", "MNE")));
        consumption(mce, "CUB", Map.of("MCE:90", "0.7", "MCE:120", "1.2"), "M2", "MBL");
        suppliersOf(mce, "CARP", "MARM");
        images(mce, "Mesa Duna", 1);

        Long com = product("COM", "Comedor Roble", "Mesa de comedor de madera maciza.", "COST_PLUS", "32000", null, "1200", "SEPARATE_CHARGE", "2500", "SEPARATE_CHARGE", 60, 1, "220", "100", "76", null, null);
        sizes(com, "COM", List.of(size("6P", "6 personas", "28000", null, "180", "76", "95"), size("8P", "8 personas", "32000", null, "220", "76", "100"),
                size("10P", "10 personas", "38000", null, "280", "76", "105")));
        assign(com, List.of(a("MAD", "ENC", "ENC", "NOG", "ROS"), a("ACA", "NAT", "NAT", "OSC", "BLM")));
        suppliersOf(com, "CARP");
        images(com, "Comedor Roble", 1);

        Long esp = product("ESP", "Espejo Sol", "Espejo con marco artesanal.", "FIXED_PRICE", "3500", "7800", "0", "IN_COST", "0", "IN_COST", 20, 3, null, null, null, null, "90");
        sizes(esp, "ESP", List.of(size("CH", "Chico", null, "5800", null, null, null, "60"), size("GR", "Grande", null, "7800", null, null, null, "90")));
        assign(esp, List.of(a("FOR", "RED", "RED", "OVA", "ORG"), a("ACA", "NAT", "NAT", "OSC", "BLM")));
        suppliersOf(esp, "HERR");
        images(esp, "Espejo Sol", 3);

        Long cam = product("CAM", "Cama Nido", "Cama con cabecera tapizada.", "COST_PLUS", "21000", null, "800", "IN_COST", "1500", "IN_COST", 45, 0, null, null, "120", null, null);
        sizes(cam, "CAM", List.of(size("MAT", "Matrimonial", "18000", null, "145", "120", "200"), size("QN", "Queen", "21000", null, "165", "120", "210"),
                size("KG", "King", "25000", null, "205", "120", "210")));
        assign(cam, List.of(a("MAD", "ENC", "ENC", "NOG", "CED"), a("TAP", "EST", "EST", "PRE", "PIE")));
        consumption(cam, "TAP", Map.of("CAM:MAT", "6", "CAM:QN", "7", "CAM:KG", "8"), "ML", "EST");
        suppliersOf(cam, "CARP", "TAPI");
        images(cam, "Cama Nido", 0);

        Long bar = product("BAR", "Silla Barbarito", "Silla infantil de madera.", "COST_PLUS", "2800", null, "150", "IN_COST", "200", "IN_COST", 20, 2, "35", "35", "60", null, null);
        assign(bar, List.of(a("MAD", "ENC", "ENC", "CED"), a("ACA", "NAT", "NAT", "BLM")));
        images(bar, "Silla Barbarito", 2);

        Long cre = product("CRE", "Credenza Lía", "Credenza con puertas de celosía.", "COST_PLUS", "22000", null, "700", "IN_COST", "1200", "IN_COST", 50, 1, "180", null, "75", "45", null);
        assign(cre, List.of(a("MAD", "NOG", "ENC", "NOG", "ROS"), a("ACA", "NAT", "NAT", "OSC")));
        images(cre, "Credenza Lía", 1);

        Long tab = product("TAB", "Taburete Coral", "Taburete alto de barra.", "COST_PLUS", "3200", null, "150", "IN_COST", "200", "IN_COST", 20, 2, null, null, "75", null, "38");
        assign(tab, List.of(a("MAD", "ENC", "ENC", "NOG")));
        images(tab, "Taburete Coral", 2);

        Long ban = product("BAN", "Banca Brisa", "Banca tapizada para pie de cama.", "COST_PLUS", "8800", null, "300", "IN_COST", "500", "IN_COST", 30, 0, "140", null, "45", "45", null);
        assign(ban, List.of(a("MAD", "ENC", "ENC", "NOG"), a("TAP", "EST", "EST", "PRE", "PIE")));
        consumption(ban, "TAP", Map.of("", "3"), "ML", "EST");
        images(ban, "Banca Brisa", 0);

        Long mla = product("MLA", "Mesa lateral Gota", "Mesa auxiliar con cubierta de piedra.", "COST_PLUS", "5200", null, "200", "IN_COST", "300", "IN_COST", 25, 1, null, null, "55", null, "45");
        assign(mla, List.of(a("MAD", "ENC", "ENC", "NOG"), a("CUB", "MBL", "MBL", "MNE")));
        consumption(mla, "CUB", Map.of("", "0.25"), "M2", "MBL");
        images(mla, "Mesa Gota", 1);

        Long cua = product("CUA", "Cuadro Horizonte", "Obra decorativa enmarcada.", "FIXED_PRICE", "1800", "4500", "0", "IN_COST", "0", "IN_COST", 10, 3, "90", null, "60", null, null);
        images(cua, "Cuadro Horizonte", 3);

        Long ped = product("PED", "Pedestal Tótem", "Pedestal escultórico de piedra.", "COST_PLUS", "6000", null, "250", "IN_COST", "400", "IN_COST", 30, 1, null, null, "100", null, "35");
        assign(ped, List.of(a("CUB", "MBL", "MBL", "MNE")));
        consumption(ped, "CUB", Map.of("", "0.4"), "M2", "MBL");
        images(ped, "Pedestal Tótem", 1);
    }

    private Long product(String cat, String name, String desc, String mode, String cost, String fixed, String pack, String packMode,
                         String freight, String freightMode, int days, int unused, String length, String width, String height, String depth,
                         String diameter) {
        Category c = categories.findByCode(cat).orElseThrow();
        var p = products.create(new ProductDtos.ProductRequest(name, null, c.getId(), desc, desc, days, "Producto de demostración", "cm",
                bd(length), bd(width), bd(height), bd(depth), bd(diameter), null, mode, bd(cost), bd(fixed), null, null, bd(pack), packMode,
                bd(freight), freightMode, BigDecimal.ZERO, null, null));
        prods.put(cat, p.id());
        return p.id();
    }

    private record SizeDef(String code, String name, String cost, String fixed, String length, String height, String depth, String diameter) {}

    private SizeDef size(String code, String name, String cost, String fixed, String length, String height, String depth) {
        return new SizeDef(code, name, cost, fixed, length, height, depth, null);
    }

    private SizeDef size(String code, String name, String cost, String fixed, String length, String height, String depth, String diameter) {
        return new SizeDef(code, name, cost, fixed, length, height, depth, diameter);
    }

    private void sizes(Long productId, String cat, List<SizeDef> defs) {
        var d = products.replaceSizes(productId, new ProductDtos.SizesRequest(defs.stream().map(s -> new ProductDtos.SizeItem(null, s.code(), s.name(),
                bd(s.cost()), bd(s.fixed()), bd(s.length()), null, bd(s.height()), bd(s.depth()), bd(s.diameter()), true)).toList()));
        d.sizes().forEach(s -> sizes.put(cat + ":" + s.code(), s.id()));
    }

    private record AttrDef(String attr, String def, List<String> options) {}

    private AttrDef a(String attr, String def, String... options) {
        return new AttrDef(attr, def, List.of(options));
    }

    private void assign(Long productId, List<AttrDef> defs) {
        products.replaceAttributes(productId, new ProductDtos.AttributesRequest(defs.stream().map(d -> new ProductDtos.AttributeItem(attrs.get(d.attr()), true,
                opts.get(d.attr() + ":" + d.def()), d.options().stream().map(o -> new ProductDtos.AllowedOptionItem(opts.get(d.attr() + ":" + o), true)).toList())).toList()));
    }

    private void consumption(Long productId, String attr, Map<String, String> bySize, String unit, String standard) {
        List<ProductDtos.ConsumptionItem> list = new ArrayList<>();
        bySize.forEach((sizeKey, qty) -> list.add(new ProductDtos.ConsumptionItem(sizeKey.isEmpty() ? null : sizes.get(sizeKey), attrs.get(attr),
                new BigDecimal(qty), unit, true, opts.get(attr + ":" + standard), null)));
        products.replaceConsumptions(productId, new ProductDtos.ConsumptionsRequest(list));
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

    // ------------------------------------------------------------------ reglas de precio (ilustrativas)
    private void seedRules() {
        rule("Encino — sin incremento (demo)", TargetType.OPTION, opts.get("MAD:ENC"), RuleType.NO_CHANGE, null, null, "0", null);
        rule("Nogal — +15% sobre costo base (demo)", TargetType.OPTION, opts.get("MAD:NOG"), RuleType.PERCENTAGE, BaseType.BASE_COST, null, "15", null);
        rule("Rosa morada — +20% sobre costo base (demo)", TargetType.OPTION, opts.get("MAD:ROS"), RuleType.PERCENTAGE, BaseType.BASE_COST, null, "20", null);
        rule("Cedro — +8% sobre costo base (demo)", TargetType.OPTION, opts.get("MAD:CED"), RuleType.PERCENTAGE, BaseType.BASE_COST, null, "8", null);
        rule("Tela estándar — sin incremento (demo)", TargetType.GRADE, grades.get("EST"), RuleType.NO_CHANGE, null, null, "0", null);
        rule("Tela premium — +$350 por metro (demo)", TargetType.GRADE, grades.get("PRE"), RuleType.PER_UNIT, BaseType.CONSUMED_QUANTITY, null, "350", "ML");
        rule("Piel — +$900 por metro (demo)", TargetType.GRADE, grades.get("PIE"), RuleType.PER_UNIT, BaseType.CONSUMED_QUANTITY, null, "900", "ML");
        rule("Tela exterior — +30% sobre precio por metro de la tela estándar (demo)", TargetType.GRADE, grades.get("EXT"), RuleType.PERCENT_OF_UNIT_PRICE, BaseType.MATERIAL_UNIT_PRICE, null, "30", null);
        rule("Terciopelo olivo — sustitución de material (demo)", TargetType.MATERIAL, mats.get("TEL-PRE-02"), RuleType.MATERIAL_SUBSTITUTION, null, null, "0", null);
        rule("Acabado natural — sin incremento (demo)", TargetType.OPTION, opts.get("ACA:NAT"), RuleType.NO_CHANGE, null, null, "0", null);
        rule("Acabado nogal oscuro — +$800 (demo)", TargetType.OPTION, opts.get("ACA:OSC"), RuleType.FIXED_AMOUNT, null, null, "800", null);
        rule("Acabado blanco mate — +$1,200 (demo)", TargetType.OPTION, opts.get("ACA:BLM"), RuleType.FIXED_AMOUNT, null, null, "1200", null);
        rule("Mármol blanco — material estándar (demo)", TargetType.MATERIAL, mats.get("MAR-BLA"), RuleType.MATERIAL_SUBSTITUTION, null, null, "0", null);
        rule("Mármol negro — sustitución de material (demo)", TargetType.MATERIAL, mats.get("MAR-NEG"), RuleType.MATERIAL_SUBSTITUTION, null, null, "0", null);
    }

    private void rule(String name, TargetType tt, Long target, RuleType type, BaseType base, ComponentType comp, String value, String unit) {
        pricing.createRule(new PricingDtos.RuleRequest(name, "Regla ilustrativa de demostración; no es una regla comercial de BÁRBARO.", tt,
                tt == TargetType.OPTION ? target : null, tt == TargetType.MATERIAL ? target : null, tt == TargetType.GRADE ? target : null,
                null, null, type, base, comp, new BigDecimal(value), unit, 100, false, true, null));
    }

    // ------------------------------------------------------------------ clientes (ficticios)
    private void seedCustomers() {
        String[][] data = {
                {"Lucía", "Herrera Campos", "", "33 1200 0001", "lucia.herrera@ejemplo.com", "Zapopan", "Jalisco"},
                {"Ricardo", "Salas Ortiz", "", "33 1200 0002", "ricardo.salas@ejemplo.com", "Guadalajara", "Jalisco"},
                {"Valeria", "Montes Rivas", "Estudio Montes", "55 1200 0003", "valeria@estudiomontes.ejemplo", "Ciudad de México", "CDMX"},
                {"Andrés", "Prieto Luna", "", "81 1200 0004", "andres.prieto@ejemplo.com", "Monterrey", "Nuevo León"},
                {"Camila", "Duarte Ibarra", "", "33 1200 0005", "camila.duarte@ejemplo.com", "Tlaquepaque", "Jalisco"},
                {"Mateo", "Robles Vega", "Casa Robles", "33 1200 0006", "mateo@casarobles.ejemplo", "Zapopan", "Jalisco"},
                {"Sofía", "Cárdenas Mora", "", "442 120 0007", "sofia.cardenas@ejemplo.com", "Querétaro", "Querétaro"},
                {"Diego", "Navarro Pineda", "Arquitectura Norte (demo)", "33 1200 0008", "diego@arqnorte.ejemplo", "Guadalajara", "Jalisco"},
                {"Renata", "Aguilar Soto", "", "33 1200 0009", "renata.aguilar@ejemplo.com", "Zapopan", "Jalisco"},
                {"Emilio", "Fuentes Lara", "", "998 120 0010", "emilio.fuentes@ejemplo.com", "Cancún", "Quintana Roo"},
                {"Paula", "Ríos Treviño", "Hotel Boutique Ríos (demo)", "33 1200 0011", "compras@hotelrios.ejemplo", "Guadalajara", "Jalisco"},
                {"Tomás", "Esquivel Paz", "", "33 1200 0012", "tomas.esquivel@ejemplo.com", "Tonalá", "Jalisco"}};
        int i = 0;
        for (String[] d : data) {
            var c = customers.create(new CustomerService.CustomerRequest(d[0], d[1], d[2].isEmpty() ? null : d[2], null, d[3], d[3], d[4],
                    "Calle Ficticia " + (100 + i), d[5], d[6], "44" + String.format("%03d", 100 + i), null, null, null, "Cliente ficticio de demostración", null));
            custs.put("C" + (i++), c.id());
        }
    }

    // ------------------------------------------------------------------ cotizaciones, pedidos y pagos
    private void seedOperations() {
        LocalDate today = LocalDate.now();
        // [cliente, mesesAtrás, estadoFinal]
        Object[][] plan = {
                {"C0", 7, "CONVERTED"}, {"C1", 6, "CONVERTED"}, {"C2", 6, "REJECTED"}, {"C3", 5, "CONVERTED"},
                {"C4", 4, "EXPIRED"}, {"C5", 4, "CONVERTED"}, {"C6", 3, "CONVERTED"}, {"C7", 2, "CONVERTED"},
                {"C8", 2, "ACCEPTED"}, {"C9", 1, "SENT"}, {"C10", 1, "CONVERTED"}, {"C11", 0, "ISSUED"},
                {"C0", 0, "DRAFT"}, {"C3", 0, "SENT"}};
        int n = 0;
        for (Object[] p : plan) {
            List<QuotationDtos.ItemRequest> items = itemsFor(n);
            var q = quotations.create(new QuotationDtos.QuotationRequest(custs.get((String) p[0]), today.plusDays(20), null,
                    n % 3 == 0 ? "Entrega en planta baja (demo)." : null, null, null, n % 4 == 1 ? "PERCENT" : null,
                    n % 4 == 1 ? new BigDecimal("5") : null, null, null, items, null));
            String target = (String) p[2];
            int monthsAgo = (int) p[1];
            if (!target.equals("DRAFT")) quotations.issue(q.id());
            switch (target) {
                case "SENT" -> quotations.changeStatus(q.id(), new QuotationDtos.StatusRequest("SENT", null));
                case "REJECTED" -> {
                    quotations.changeStatus(q.id(), new QuotationDtos.StatusRequest("SENT", null));
                    quotations.changeStatus(q.id(), new QuotationDtos.StatusRequest("REJECTED", "El cliente pospuso el proyecto (demo)."));
                }
                case "EXPIRED" -> quotations.changeStatus(q.id(), new QuotationDtos.StatusRequest("EXPIRED", null));
                case "ACCEPTED" -> quotations.changeStatus(q.id(), new QuotationDtos.StatusRequest("ACCEPTED", null));
                case "CONVERTED" -> {
                    quotations.changeStatus(q.id(), new QuotationDtos.StatusRequest("SENT", null));
                    quotations.changeStatus(q.id(), new QuotationDtos.StatusRequest("ACCEPTED", null));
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
        List<QuotationDtos.ItemRequest> list = new ArrayList<>();
        switch (n % 5) {
            case 0 -> {
                list.add(item("SOF", "SOF:3P", Map.of("MAD", "NOG", "TAP", "PRE", "ACA", "NAT"), 1));
                list.add(item("MCE", "MCE:120", Map.of("MAD", "NOG", "CUB", "MNE"), 1));
            }
            case 1 -> {
                list.add(item("CAM", "CAM:KG", Map.of("MAD", "ENC", "TAP", "PIE"), 1));
                list.add(item("BAN", null, Map.of("MAD", "ENC", "TAP", "PRE"), 1));
                list.add(item("ESP", "ESP:GR", Map.of("FOR", "RED", "ACA", "OSC"), 2));
            }
            case 2 -> {
                list.add(item("COM", "COM:8P", Map.of("MAD", "ROS", "ACA", "NAT"), 1));
                list.add(item("TAB", null, Map.of("MAD", "NOG"), 4));
            }
            case 3 -> {
                list.add(item("SAC", null, Map.of("MAD", "CED", "TAP", "PRE"), 2));
                list.add(item("MLA", null, Map.of("MAD", "ENC", "CUB", "MBL"), 2));
                list.add(item("CUA", null, Map.of(), 1));
            }
            default -> {
                list.add(item("SOF", "SOF:MOD", Map.of("MAD", "ENC", "TAP", "TOL", "ACA", "BLM"), 1));
                list.add(item("CRE", null, Map.of("MAD", "NOG", "ACA", "OSC"), 1));
                list.add(item("BAR", null, Map.of("MAD", "CED", "ACA", "BLM"), 3));
            }
        }
        return list;
    }

    private QuotationDtos.ItemRequest item(String cat, String sizeKey, Map<String, String> sel, int qty) {
        List<PricingDtos.SelectionRequest> s = new ArrayList<>();
        sel.forEach((attr, opt) -> s.add(new PricingDtos.SelectionRequest(attrs.get(attr), opts.get(attr + ":" + opt))));
        return new QuotationDtos.ItemRequest(null, prods.get(cat), sizeKey == null ? null : sizes.get(sizeKey), s, qty, null, null, null);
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
