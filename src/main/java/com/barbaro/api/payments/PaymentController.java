package com.barbaro.api.payments;

import com.barbaro.api.common.PageResponse;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/payments")
@Tag(name = "Anticipos y pagos")
public class PaymentController {
    private final PaymentService service;
    private final CustomerLedgerService ledger;

    public PaymentController(PaymentService service, CustomerLedgerService ledger) {
        this.service = service;
        this.ledger = ledger;
    }

    @GetMapping("/customer-ledger")
    @PreAuthorize("hasAuthority('CUSTOMER_PAYMENTS_VIEW')")
    @io.swagger.v3.oas.annotations.Operation(summary = "Anticipos y pagos: anticipo pagado, saldo e historial con acumulados por pedido")
    public CustomerLedgerService.Ledger ledger(@RequestParam(required = false) Long customerId) {
        return ledger.ledger(customerId);
    }

    @GetMapping("/receivables")
    @PreAuthorize("hasAuthority('CUSTOMER_PAYMENTS_VIEW')")
    @Operation(summary = "Cuentas por cobrar por pedido")
    public List<PaymentService.ReceivableDto> receivables(@RequestParam(required = false) Long customerId,
                                                          @RequestParam(required = false) String financialStatus,
                                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                          @RequestParam(required = false) String q) {
        return service.receivables(customerId, financialStatus, from, to, q);
    }

    @GetMapping("/payables")
    @PreAuthorize("hasAuthority('SUPPLIER_PAYMENTS_VIEW')")
    @Operation(summary = "Cuentas por pagar por proveedor y pedido")
    public List<PaymentService.PayableDto> payables(@RequestParam(required = false) Long supplierId,
                                                    @RequestParam(required = false) Long orderId,
                                                    @RequestParam(required = false) String q) {
        return service.payables(supplierId, orderId, q);
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAnyAuthority('CUSTOMER_PAYMENTS_VIEW','SUPPLIER_PAYMENTS_VIEW')")
    @Operation(summary = "Indicadores: por cobrar, por pagar, cobros y pagos del periodo (la diferencia NO es utilidad neta)")
    public PaymentService.FinanceSummary summary(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.summary(from, to, CurrentUser.has(Perms.CUSTOMER_PAYMENTS_VIEW), CurrentUser.has(Perms.SUPPLIER_PAYMENTS_VIEW));
    }

    @GetMapping("/customers")
    @PreAuthorize("hasAuthority('CUSTOMER_PAYMENTS_VIEW')")
    public PageResponse<PaymentService.PaymentDto> customerPayments(@RequestParam(required = false) Long customerId,
                                                                    @RequestParam(required = false) Long orderId,
                                                                    @RequestParam(required = false) PaymentEnums.Method method,
                                                                    @RequestParam(required = false) PaymentEnums.Status status,
                                                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                                    @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return service.customerPayments(customerId, orderId, method, status, from, to, page, size);
    }

    @GetMapping("/suppliers")
    @PreAuthorize("hasAuthority('SUPPLIER_PAYMENTS_VIEW')")
    public PageResponse<PaymentService.PaymentDto> supplierPayments(@RequestParam(required = false) Long supplierId,
                                                                    @RequestParam(required = false) Long orderId,
                                                                    @RequestParam(required = false) PaymentEnums.Method method,
                                                                    @RequestParam(required = false) PaymentEnums.Status status,
                                                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                                    @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return service.supplierPayments(supplierId, orderId, method, status, from, to, page, size);
    }

    @PostMapping("/customers/{id}/void")
    @PreAuthorize("hasAuthority('PAYMENTS_VOID') and hasAuthority('CUSTOMER_PAYMENTS_VIEW')")
    @Operation(summary = "Anular cobro (motivo obligatorio; nunca se elimina)")
    public PaymentService.PaymentDto voidCustomer(@PathVariable Long id, @Valid @RequestBody PaymentService.VoidRequest req) {
        return service.voidCustomerPayment(id, req);
    }

    @PostMapping("/suppliers/{id}/void")
    @PreAuthorize("hasAuthority('PAYMENTS_VOID') and hasAuthority('SUPPLIER_PAYMENTS_VIEW')")
    @Operation(summary = "Anular pago a proveedor (motivo obligatorio; nunca se elimina)")
    public PaymentService.PaymentDto voidSupplier(@PathVariable Long id, @Valid @RequestBody PaymentService.VoidRequest req) {
        return service.voidSupplierPayment(id, req);
    }
}
