package com.barbaro.api.customers;

import com.barbaro.api.audit.AuditService;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.Codes;
import com.barbaro.api.common.PageResponse;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class CustomerService {
    private final CustomerRepository repo;
    private final AuditService audit;

    public record CustomerDto(Long id, String firstName, String lastName, String displayName, String tradeName, String legalName,
                              String whatsapp, String email, String address, String city, String state,
                              String postalCode, String rfc, String taxRegime, String taxNotes, String notes, boolean active,
                              Instant createdAt, Instant updatedAt, Long version) {}

    public record CustomerRequest(@NotBlank(message = "Escribe el nombre.") @Size(max = 100) String firstName,
                                  @Size(max = 100) String lastName, @Size(max = 150) String tradeName,
                                  @Size(max = 200) String legalName, @Size(max = 40) String whatsapp,
                                  @Email(message = "Correo no válido.") @Size(max = 180) String email,
                                  @Size(max = 300) String address, @Size(max = 100) String city, @Size(max = 100) String state,
                                  @Pattern(regexp = "^$|^[0-9]{5}$", message = "El código postal debe tener 5 dígitos.") String postalCode,
                                  @Pattern(regexp = "^$|^[A-Za-zÑñ&]{3,4}[0-9]{6}[A-Za-z0-9]{3}$", message = "RFC no válido.") String rfc,
                                  @Size(max = 150) String taxRegime, @Size(max = 500) String taxNotes,
                                  @Size(max = 2000) String notes, Long version) {}

    public record DuplicateWarning(Long id, String displayName, String whatsapp, String email, String reason) {}

    /** Alta rápida desde la cotización: basta con el nombre. */
    public record QuickCustomerRequest(@NotBlank(message = "Escribe el nombre del cliente.") @Size(max = 200) String name,
                                       @Size(max = 40) String whatsapp,
                                       @Email(message = "Correo no válido.") @Size(max = 180) String email) {}

    public CustomerService(CustomerRepository repo, AuditService audit) {
        this.repo = repo;
        this.audit = audit;
    }

    private static final Map<String, String> SORT = Map.of("name", "first_name", "createdAt", "created_at", "city", "city");

    @Transactional(readOnly = true)
    public PageResponse<CustomerDto> list(String q, Boolean active, Integer page, Integer size, String sort) {
        String[] parts = (sort == null || sort.isBlank() ? "name,asc" : sort).split(",");
        String column = SORT.getOrDefault(parts[0], "first_name");
        Sort.Direction dir = parts.length > 1 && parts[1].equalsIgnoreCase("desc") ? Sort.Direction.DESC : Sort.Direction.ASC;
        var pageable = PageRequest.of(page == null ? 0 : Math.max(page, 0), size == null ? 20 : Math.min(Math.max(size, 1), 100),
                Sort.by(dir, column).and(Sort.by(Sort.Direction.DESC, "id")));
        String like = Codes.like(q);
        String digits = q == null ? null : q.replaceAll("[^0-9]", "");
        String digitsLike = digits == null || digits.length() < 3 ? "§" : "%" + digits + "%";
        return PageResponse.of(repo.search(like, digitsLike, active, pageable), CustomerService::toDto);
    }

    @Transactional(readOnly = true)
    public CustomerDto get(Long id) {
        return toDto(find(id));
    }

    @Transactional(readOnly = true)
    public List<DuplicateWarning> duplicates(Long excludeId, String firstName, String lastName, String phone, String email) {
        String name = firstName == null || firstName.isBlank() ? null : (firstName.trim() + " " + (lastName == null ? "" : lastName.trim())).trim();
        String digits = phone == null ? null : phone.replaceAll("[^0-9]", "");
        if (digits != null && digits.length() > 10) digits = digits.substring(digits.length() - 10);
        if (digits != null && digits.isEmpty()) digits = null;
        String mail = email == null || email.isBlank() ? null : email.trim();
        final String d = digits;
        return repo.findPossibleDuplicates(excludeId, mail, d, name).stream().map(c -> {
            String reason;
            if (mail != null && mail.equalsIgnoreCase(c.getEmail())) reason = "Mismo correo";
            else if (d != null && c.getWhatsapp() != null && c.getWhatsapp().replaceAll("[^0-9]", "").endsWith(d)) reason = "Mismo WhatsApp";
            else reason = "Mismo nombre";
            return new DuplicateWarning(c.getId(), c.displayName(), c.getWhatsapp(), c.getEmail(), reason);
        }).toList();
    }

    @Transactional
    public CustomerDto create(CustomerRequest req) {
        Customer c = new Customer();
        apply(c, req);
        c.setCreatedBy(com.barbaro.api.security.CurrentUser.id());
        repo.save(c);
        audit.record("CUSTOMER_CREATED", "CUSTOMER", c.getId(), "Registró al cliente " + c.displayName());
        return toDto(c);
    }

    @Transactional
    public CustomerDto quickCreate(QuickCustomerRequest req) {
        String name = req.name().trim().replaceAll("\s+", " ");
        int sp = name.indexOf(' ');
        Customer c = new Customer();
        c.setFirstName(sp > 0 ? name.substring(0, sp) : name);
        c.setLastName(sp > 0 ? name.substring(sp + 1) : null);
        c.setWhatsapp(Codes.blankToNull(req.whatsapp()));
        c.setEmail(req.email() == null || req.email().isBlank() ? null : req.email().trim().toLowerCase(Locale.ROOT));
        c.setCreatedBy(com.barbaro.api.security.CurrentUser.id());
        repo.save(c);
        audit.record("CUSTOMER_CREATED", "CUSTOMER", c.getId(), "Registró al cliente " + c.displayName() + " desde una cotización");
        return toDto(c);
    }

    @Transactional
    public CustomerDto update(Long id, CustomerRequest req) {
        Customer c = find(id);
        if (req.version() != null && !req.version().equals(c.getVersion())) {
            throw new org.springframework.orm.ObjectOptimisticLockingFailureException(Customer.class, id);
        }
        apply(c, req);
        repo.save(c);
        audit.record("CUSTOMER_UPDATED", "CUSTOMER", id, "Modificó al cliente " + c.displayName());
        return toDto(c);
    }

    @Transactional
    public CustomerDto setStatus(Long id, boolean active) {
        Customer c = find(id);
        c.setActive(active);
        repo.save(c);
        audit.record(active ? "CUSTOMER_ENABLED" : "CUSTOMER_DISABLED", "CUSTOMER", id, (active ? "Reactivó" : "Desactivó") + " al cliente " + c.displayName());
        return toDto(c);
    }

    @Transactional
    public void delete(Long id) {
        Customer c = find(id);
        if (repo.hasOperations(id)) {
            throw ApiException.business("CUSTOMER_IN_USE", "El cliente tiene cotizaciones o pedidos. Puedes desactivarlo, pero no eliminarlo.");
        }
        repo.delete(c);
        audit.record("CUSTOMER_DELETED", "CUSTOMER", id, "Eliminó al cliente " + c.displayName());
    }

    public Customer find(Long id) {
        return repo.findById(id).orElseThrow(() -> ApiException.notFound("El cliente"));
    }

    private static void apply(Customer c, CustomerRequest r) {
        c.setFirstName(r.firstName().trim());
        c.setLastName(Codes.blankToNull(r.lastName()));
        c.setTradeName(Codes.blankToNull(r.tradeName()));
        c.setLegalName(Codes.blankToNull(r.legalName()));
        c.setWhatsapp(Codes.blankToNull(r.whatsapp()));
        c.setEmail(r.email() == null || r.email().isBlank() ? null : r.email().trim().toLowerCase(Locale.ROOT));
        c.setAddress(Codes.blankToNull(r.address()));
        c.setCity(Codes.blankToNull(r.city()));
        c.setState(Codes.blankToNull(r.state()));
        c.setPostalCode(Codes.blankToNull(r.postalCode()));
        c.setRfc(r.rfc() == null || r.rfc().isBlank() ? null : r.rfc().trim().toUpperCase(Locale.ROOT));
        c.setTaxRegime(Codes.blankToNull(r.taxRegime()));
        c.setTaxNotes(Codes.blankToNull(r.taxNotes()));
        c.setNotes(Codes.blankToNull(r.notes()));
    }

    public static CustomerDto toDto(Customer c) {
        return new CustomerDto(c.getId(), c.getFirstName(), c.getLastName(), c.displayName(), c.getTradeName(), c.getLegalName(),
                c.getWhatsapp(), c.getEmail(), c.getAddress(), c.getCity(), c.getState(), c.getPostalCode(), c.getRfc(),
                c.getTaxRegime(), c.getTaxNotes(), c.getNotes(), c.isActive(), c.getCreatedAt(), c.getUpdatedAt(), c.getVersion());
    }

}
