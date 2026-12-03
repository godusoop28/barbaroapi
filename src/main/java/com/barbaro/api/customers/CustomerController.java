package com.barbaro.api.customers;

import com.barbaro.api.common.PageResponse;
import com.barbaro.api.orders.OrderDtos;
import com.barbaro.api.orders.OrderService;
import com.barbaro.api.payments.PaymentService;
import com.barbaro.api.quotations.QuotationDtos;
import com.barbaro.api.quotations.QuotationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.barbaro.api.customers.CustomerService.*;

@RestController
@RequestMapping("/api/v1/customers")
@Tag(name = "Clientes")
public class CustomerController {
    private final CustomerService service;
    private final QuotationService quotations;
    private final OrderService orders;
    private final PaymentService payments;

    public CustomerController(CustomerService service, QuotationService quotations, OrderService orders, PaymentService payments) {
        this.service = service;
        this.quotations = quotations;
        this.orders = orders;
        this.payments = payments;
    }

    public record StatusRequest(@NotNull Boolean active) {}

    @GetMapping
    @PreAuthorize("hasAnyAuthority('CUSTOMERS_MANAGE','QUOTATIONS_VIEW')")
    @Operation(summary = "Buscar por nombre, WhatsApp, correo o folio relacionado")
    public PageResponse<CustomerDto> list(@RequestParam(required = false) String q, @RequestParam(required = false) Boolean active,
                                          @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
                                          @RequestParam(required = false) String sort) {
        return service.list(q, active, page, size, sort);
    }

    @GetMapping("/duplicates")
    @PreAuthorize("hasAuthority('CUSTOMERS_MANAGE')")
    @Operation(summary = "Detectar posibles clientes duplicados antes de guardar")
    public List<DuplicateWarning> duplicates(@RequestParam(required = false) Long excludeId, @RequestParam(required = false) String firstName,
                                             @RequestParam(required = false) String lastName, @RequestParam(required = false) String whatsapp,
                                             @RequestParam(required = false) String email) {
        return service.duplicates(excludeId, firstName, lastName, whatsapp, email);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('CUSTOMERS_MANAGE')")
    public CustomerDto create(@Valid @RequestBody CustomerRequest req) {
        return service.create(req);
    }

    @PostMapping("/quick")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyAuthority('CUSTOMERS_MANAGE','QUOTATIONS_CREATE')")
    @Operation(summary = "Alta rápida de cliente desde la cotización (sólo nombre)")
    public CustomerDto quick(@Valid @RequestBody QuickCustomerRequest req) {
        return service.quickCreate(req);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('CUSTOMERS_MANAGE','QUOTATIONS_VIEW')")
    public CustomerDto get(@PathVariable Long id) {
        return service.get(id);
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('CUSTOMERS_MANAGE')")
    public CustomerDto update(@PathVariable Long id, @Valid @RequestBody CustomerRequest req) {
        return service.update(id, req);
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAuthority('CUSTOMERS_MANAGE')")
    public CustomerDto status(@PathVariable Long id, @Valid @RequestBody StatusRequest req) {
        return service.setStatus(id, req.active());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('CUSTOMERS_MANAGE')")
    @Operation(summary = "Eliminar cliente sin operaciones (con historial sólo puede desactivarse)")
    public void delete(@PathVariable Long id) {
        service.delete(id);
    }

    @GetMapping("/{id}/quotations")
    @PreAuthorize("hasAuthority('QUOTATIONS_VIEW')")
    public PageResponse<QuotationDtos.QuotationListItem> quotations(@PathVariable Long id, @RequestParam(required = false) Integer page,
                                                                    @RequestParam(required = false) Integer size) {
        service.find(id);
        return quotations.list(null, id, null, null, null, page, size, "createdAt,desc");
    }

    @GetMapping("/{id}/orders")
    @PreAuthorize("hasAuthority('ORDERS_VIEW')")
    public PageResponse<OrderDtos.OrderListItem> orders(@PathVariable Long id, @RequestParam(required = false) Integer page,
                                                        @RequestParam(required = false) Integer size) {
        service.find(id);
        return orders.list(null, id, null, null, null, null, null, page, size, "createdAt,desc");
    }

    @GetMapping("/{id}/payments")
    @PreAuthorize("hasAuthority('CUSTOMER_PAYMENTS_VIEW')")
    public PageResponse<PaymentService.PaymentDto> payments(@PathVariable Long id, @RequestParam(required = false) Integer page,
                                                            @RequestParam(required = false) Integer size) {
        service.find(id);
        return payments.customerPayments(id, null, null, null, null, null, page, size);
    }

    @GetMapping("/{id}/balance")
    @PreAuthorize("hasAuthority('CUSTOMER_PAYMENTS_VIEW')")
    @Operation(summary = "Saldos pendientes del cliente por pedido")
    public List<PaymentService.ReceivableDto> balance(@PathVariable Long id) {
        service.find(id);
        return payments.receivables(id, null, null, null, null);
    }
}
