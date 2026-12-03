package com.barbaro.api.orders;

import com.barbaro.api.common.PageResponse;
import com.barbaro.api.payments.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static com.barbaro.api.orders.OrderDtos.*;

@RestController
@RequestMapping("/api/v1/orders")
@Tag(name = "Pedidos")
public class OrderController {
    private final OrderService service;
    private final PaymentService payments;
    private final com.barbaro.api.documents.DocumentPdfService pdf;

    public OrderController(OrderService service, PaymentService payments, com.barbaro.api.documents.DocumentPdfService pdf) {
        this.service = service;
        this.payments = payments;
        this.pdf = pdf;
    }

    @PutMapping("/{id}/pdf-options")
    @PreAuthorize("hasAuthority('ORDERS_VIEW')")
    @Operation(summary = "Guardar los elementos visibles del PDF del pedido")
    public OrderDetail pdfOptions(@PathVariable Long id, @RequestBody com.barbaro.api.documents.PdfOptions options) {
        return service.updatePdfOptions(id, options);
    }

    @GetMapping("/{id}/pdf")
    @PreAuthorize("hasAuthority('ORDERS_VIEW')")
    @Operation(summary = "PDF del pedido con pagado y saldo (sin costos)")
    public org.springframework.http.ResponseEntity<byte[]> pdf(@PathVariable Long id, @RequestParam(defaultValue = "true") boolean download) {
        return com.barbaro.api.documents.DocumentPdfService.response(pdf.order(id, null), download);
    }

    @PostMapping("/{id}/pdf-preview")
    @PreAuthorize("hasAuthority('ORDERS_VIEW')")
    public org.springframework.http.ResponseEntity<byte[]> pdfPreview(@PathVariable Long id, @RequestBody com.barbaro.api.documents.PdfOptions options) {
        return com.barbaro.api.documents.DocumentPdfService.response(pdf.order(id, options), false);
    }

    @GetMapping
    @PreAuthorize("hasAuthority('ORDERS_VIEW')")
    public PageResponse<OrderListItem> list(@RequestParam(required = false) String q, @RequestParam(required = false) Long customerId,
                                            @RequestParam(required = false) Set<Order.Status> status,
                                            @RequestParam(required = false) Set<Order.FinancialStatus> financialStatus,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                            @RequestParam(required = false) Long supplierId,
                                            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
                                            @RequestParam(required = false) String sort) {
        return service.list(q, customerId, status, financialStatus, from, to, supplierId, page, size, sort);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('ORDERS_VIEW')")
    public OrderDetail get(@PathVariable Long id) {
        return service.get(id);
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('ORDERS_MANAGE')")
    @Operation(summary = "Actualizar fecha estimada, dirección y observaciones (los importes no se editan)")
    public OrderDetail update(@PathVariable Long id, @Valid @RequestBody OrderUpdateRequest req) {
        return service.update(id, req);
    }

    @PostMapping("/{id}/status")
    @PreAuthorize("hasAuthority('ORDERS_MANAGE')")
    @Operation(summary = "Cambiar estado operativo (independiente del estado de pago)")
    public OrderDetail status(@PathVariable Long id, @Valid @RequestBody OrderStatusRequest req) {
        return service.changeStatus(id, req);
    }

    @GetMapping("/{id}/suppliers")
    @PreAuthorize("hasAnyAuthority('ORDERS_VIEW','SUPPLIER_PAYMENTS_VIEW')")
    public List<AssignmentDto> suppliers(@PathVariable Long id) {
        return service.listAssignments(id);
    }

    @PostMapping("/{id}/suppliers")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ORDERS_MANAGE') and hasAnyAuthority('SUPPLIER_PAYMENTS_VIEW','COSTS_VIEW')")
    @Operation(summary = "Asignar proveedor al pedido con su costo acordado")
    public AssignmentDto addSupplier(@PathVariable Long id, @Valid @RequestBody AssignmentRequest req) {
        return service.createAssignment(id, req);
    }

    @PatchMapping("/{id}/suppliers/{assignmentId}")
    @PreAuthorize("hasAuthority('ORDERS_MANAGE') and hasAnyAuthority('SUPPLIER_PAYMENTS_VIEW','COSTS_VIEW')")
    public AssignmentDto updateSupplier(@PathVariable Long id, @PathVariable Long assignmentId, @Valid @RequestBody AssignmentRequest req) {
        return service.updateAssignment(id, assignmentId, req);
    }

    @GetMapping("/{id}/customer-payments")
    @PreAuthorize("hasAuthority('CUSTOMER_PAYMENTS_VIEW')")
    public List<PaymentService.PaymentDto> customerPayments(@PathVariable Long id) {
        return payments.orderCustomerPayments(id);
    }

    @PostMapping("/{id}/customer-payments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('CUSTOMER_PAYMENTS_REGISTER')")
    @Operation(summary = "Registrar anticipo, abono o liquidación del cliente")
    public PaymentService.PaymentDto addCustomerPayment(@PathVariable Long id, @Valid @RequestBody PaymentService.PaymentRequest req,
                                                        @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        PaymentService.PaymentRequest r = key != null && req.idempotencyKey() == null
                ? new PaymentService.PaymentRequest(req.paymentDate(), req.amount(), req.method(), req.reference(), req.attachmentId(),
                req.notes(), req.orderSupplierId(), key) : req;
        return payments.registerCustomerPayment(id, r);
    }

    @GetMapping("/{id}/supplier-payments")
    @PreAuthorize("hasAuthority('SUPPLIER_PAYMENTS_VIEW')")
    public List<PaymentService.PaymentDto> supplierPayments(@PathVariable Long id) {
        return payments.orderSupplierPayments(id);
    }

    @PostMapping("/{id}/supplier-payments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SUPPLIER_PAYMENTS_REGISTER')")
    @Operation(summary = "Registrar pago (anticipo, abono o liquidación) a un proveedor del pedido")
    public PaymentService.PaymentDto addSupplierPayment(@PathVariable Long id, @Valid @RequestBody PaymentService.PaymentRequest req,
                                                        @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        PaymentService.PaymentRequest r = key != null && req.idempotencyKey() == null
                ? new PaymentService.PaymentRequest(req.paymentDate(), req.amount(), req.method(), req.reference(), req.attachmentId(),
                req.notes(), req.orderSupplierId(), key) : req;
        return payments.registerSupplierPayment(id, r);
    }
}
