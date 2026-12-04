package com.barbaro.api.suppliers;

import com.barbaro.api.common.PageResponse;
import com.barbaro.api.orders.OrderDtos;
import com.barbaro.api.orders.OrderService;
import com.barbaro.api.payments.PaymentService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.barbaro.api.suppliers.SupplierService.*;

@RestController
@RequestMapping("/api/v1/suppliers")
@Tag(name = "Proveedores")
public class SupplierController {
    private final SupplierService service;
    private final OrderService orders;
    private final PaymentService payments;

    public SupplierController(SupplierService service, OrderService orders, PaymentService payments) {
        this.service = service;
        this.orders = orders;
        this.payments = payments;
    }

    public record StatusRequest(@NotNull Boolean active) {}

    @GetMapping
    @PreAuthorize("hasAnyAuthority('SUPPLIERS_MANAGE','SUPPLIER_PAYMENTS_VIEW','PRODUCTS_VIEW','ORDERS_MANAGE')")
    public PageResponse<SupplierDto> list(@RequestParam(required = false) String q, @RequestParam(required = false) Boolean active,
                                          @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
                                          @RequestParam(required = false) String sort) {
        return service.list(q, active, page, size, sort);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SUPPLIERS_MANAGE')")
    public SupplierDto create(@Valid @RequestBody SupplierRequest req) {
        return service.create(req);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('SUPPLIERS_MANAGE','SUPPLIER_PAYMENTS_VIEW')")
    public SupplierDto get(@PathVariable Long id) {
        return service.get(id);
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('SUPPLIERS_MANAGE')")
    public SupplierDto update(@PathVariable Long id, @Valid @RequestBody SupplierRequest req) {
        return service.update(id, req);
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAuthority('SUPPLIERS_MANAGE')")
    public SupplierDto status(@PathVariable Long id, @Valid @RequestBody StatusRequest req) {
        return service.setStatus(id, req.active());
    }

    @GetMapping("/{id}/products")
    @PreAuthorize("hasAnyAuthority('SUPPLIERS_MANAGE','PRODUCTS_VIEW')")
    public List<SupplierProductDto> products(@PathVariable Long id) {
        return service.products(id);
    }

    @GetMapping("/{id}/product-costs")
    @PreAuthorize("hasAuthority('COSTS_VIEW')")
    public List<SupplierProductCostDto> productCosts(@PathVariable Long id) {
        return service.productCosts(id);
    }

    @GetMapping("/{id}/materials")
    @PreAuthorize("hasAnyAuthority('SUPPLIERS_MANAGE','MATERIALS_MANAGE')")
    public List<SupplierMaterialDto> materials(@PathVariable Long id) {
        return service.materials(id);
    }

    @PutMapping("/{id}/materials")
    @PreAuthorize("hasAuthority('SUPPLIERS_MANAGE')")
    public List<SupplierMaterialDto> replaceMaterials(@PathVariable Long id, @Valid @RequestBody MaterialsRequest req) {
        return service.replaceMaterials(id, req);
    }

    @GetMapping("/{id}/orders")
    @PreAuthorize("hasAuthority('ORDERS_VIEW')")
    public PageResponse<OrderDtos.OrderListItem> orders(@PathVariable Long id, @RequestParam(required = false) Integer page,
                                                        @RequestParam(required = false) Integer size) {
        service.find(id);
        return orders.list(null, null, null, null, null, null, id, page, size, "createdAt,desc");
    }

    @GetMapping("/{id}/payments")
    @PreAuthorize("hasAuthority('SUPPLIER_PAYMENTS_VIEW')")
    public PageResponse<PaymentService.PaymentDto> payments(@PathVariable Long id, @RequestParam(required = false) Integer page,
                                                            @RequestParam(required = false) Integer size) {
        service.find(id);
        return payments.supplierPayments(id, null, null, null, null, null, page, size);
    }

    @GetMapping("/{id}/balance")
    @PreAuthorize("hasAuthority('SUPPLIER_PAYMENTS_VIEW')")
    public List<PaymentService.PayableDto> balance(@PathVariable Long id) {
        service.find(id);
        return payments.payables(id, null, null);
    }
}
