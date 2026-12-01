package com.barbaro.api.flows;

import com.barbaro.api.common.ApiException;
import com.barbaro.api.orders.OrderDtos;
import com.barbaro.api.orders.OrderService;
import com.barbaro.api.payments.PaymentEnums;
import com.barbaro.api.payments.PaymentService;
import com.barbaro.api.quotations.QuotationDtos;
import com.barbaro.api.quotations.QuotationService;
import com.barbaro.api.suppliers.SupplierService;
import com.barbaro.api.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentsIntegrationTest extends IntegrationTest {

    @Autowired QuotationService quotations;
    @Autowired OrderService orders;
    @Autowired PaymentService payments;
    @Autowired SupplierService suppliers;
    @Autowired JdbcTemplate jdbc;

    /** Crea un pedido y fija su total a $50,000 (escenario del documento de especificaciones). */
    private Long orderOf50k() {
        data.asAdmin();
        var q = data.draft(List.of(data.illustrativeItem(1, null)));
        quotations.issue(q.id());
        quotations.changeStatus(q.id(), new QuotationDtos.StatusRequest("ACCEPTED", null));
        Long id = quotations.convertToOrder(q.id()).orderId();
        jdbc.update("update orders set total = 50000, balance = 50000, advance_required = 30000 where id = ?", id);
        return id;
    }

    private PaymentService.PaymentRequest req(String amount) {
        return new PaymentService.PaymentRequest(LocalDate.now(), new BigDecimal(amount), PaymentEnums.Method.TRANSFER, null, null, null, null, null);
    }

    @Test
    void customerScenarioFromDocument() {
        Long order = orderOf50k();
        var p1 = payments.registerCustomerPayment(order, req("15000"));
        payments.registerCustomerPayment(order, req("10000"));
        payments.registerCustomerPayment(order, req("5000"));
        var o = orders.get(order);
        assertThat(o.totalPaid()).isEqualByComparingTo("30000");
        assertThat(o.balance()).isEqualByComparingTo("20000");
        assertThat(o.financialStatus()).isEqualTo("ADVANCE_COVERED");
        assertThat(p1.kind()).isEqualTo("ADVANCE");
        // Anulación con motivo
        payments.voidCustomerPayment(p1.id(), new PaymentService.VoidRequest("Transferencia rechazada por el banco"));
        o = orders.get(order);
        assertThat(o.totalPaid()).isEqualByComparingTo("15000");
        assertThat(o.balance()).isEqualByComparingTo("35000");
        assertThat(o.financialStatus()).isEqualTo("PARTIAL_ADVANCE");
        assertThatThrownBy(() -> payments.voidCustomerPayment(p1.id(), new PaymentService.VoidRequest("otra vez más")))
                .isInstanceOf(ApiException.class);
        // El movimiento anulado se conserva
        assertThat(payments.orderCustomerPayments(order)).hasSize(3);
        // Liquidación
        var last = payments.registerCustomerPayment(order, req("35000"));
        assertThat(last.kind()).isEqualTo("SETTLEMENT");
        assertThat(orders.get(order).financialStatus()).isEqualTo("PAID");
    }

    @Test
    void overpaymentIsRejectedByDefault() {
        Long order = orderOf50k();
        assertThatThrownBy(() -> payments.registerCustomerPayment(order, req("50000.01"))).isInstanceOf(ApiException.class)
                .hasMessageContaining("supera el saldo");
    }

    @Test
    void idempotencyKeyPreventsDuplicates() {
        Long order = orderOf50k();
        var r = new PaymentService.PaymentRequest(LocalDate.now(), new BigDecimal("1000"), PaymentEnums.Method.CASH, null, null, null, null, "key-123");
        var a = payments.registerCustomerPayment(order, r);
        var b = payments.registerCustomerPayment(order, r);
        assertThat(a.id()).isEqualTo(b.id());
        assertThat(orders.get(order).totalPaid()).isEqualByComparingTo("1000");
    }

    @Test
    void concurrentPaymentsNeverExceedBalance() throws Exception {
        Long order = orderOf50k();
        ExecutorService pool = Executors.newFixedThreadPool(6);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> res = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            res.add(pool.submit(() -> {
                data.asAdmin();
                start.await();
                try {
                    payments.registerCustomerPayment(order, req("20000"));
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }));
        }
        start.countDown();
        int ok = 0;
        for (Future<Boolean> f : res) if (f.get(30, TimeUnit.SECONDS)) ok++;
        pool.shutdown();
        assertThat(ok).isEqualTo(2); // 2 × 20,000 = 40,000; el tercero excedería el saldo
        data.asAdmin();
        assertThat(orders.get(order).totalPaid()).isEqualByComparingTo("40000");
    }

    @Test
    void supplierScenarioFromDocument() {
        Long order = orderOf50k();
        Long supplier = suppliers.create(new SupplierService.SupplierRequest("Carpintería Prueba", null, null, null, null, null, null, null, null, null, null)).id();
        Long other = suppliers.create(new SupplierService.SupplierRequest("Tapicería Prueba", null, null, null, null, null, null, null, null, null, null)).id();
        var a = orders.createAssignment(order, new OrderDtos.AssignmentRequest(supplier, "Carpintería", new BigDecimal("28000"),
                new BigDecimal("8000"), null, null, null, null, null));
        var b = orders.createAssignment(order, new OrderDtos.AssignmentRequest(other, "Tapicería", new BigDecimal("6000"),
                BigDecimal.ZERO, null, null, null, null, null));
        payments.registerSupplierPayment(order, new PaymentService.PaymentRequest(LocalDate.now(), new BigDecimal("8000"), PaymentEnums.Method.TRANSFER, null, null, null, a.id(), null));
        payments.registerSupplierPayment(order, new PaymentService.PaymentRequest(LocalDate.now(), new BigDecimal("6000"), PaymentEnums.Method.TRANSFER, null, null, null, a.id(), null));
        var list = orders.listAssignments(order);
        var ca = list.stream().filter(x -> x.id().equals(a.id())).findFirst().orElseThrow();
        var cb = list.stream().filter(x -> x.id().equals(b.id())).findFirst().orElseThrow();
        assertThat(ca.totalPaid()).isEqualByComparingTo("14000");
        assertThat(ca.balance()).isEqualByComparingTo("14000");
        assertThat(cb.totalPaid()).isEqualByComparingTo("0"); // no se mezclan proveedores
        assertThatThrownBy(() -> payments.registerSupplierPayment(order, new PaymentService.PaymentRequest(LocalDate.now(),
                new BigDecimal("14000.01"), PaymentEnums.Method.TRANSFER, null, null, null, a.id(), null))).isInstanceOf(ApiException.class);
        // Un pago de proveedor no puede registrarse en otro pedido
        Long order2 = orderOf50k();
        assertThatThrownBy(() -> payments.registerSupplierPayment(order2, new PaymentService.PaymentRequest(LocalDate.now(),
                new BigDecimal("10"), PaymentEnums.Method.TRANSFER, null, null, null, a.id(), null))).isInstanceOf(ApiException.class);
        var payables = payments.payables(null, order, null);
        assertThat(payables).hasSize(2);
    }

    @Test
    void cancelledOrderRejectsPaymentsAndStatusesAreValidated() {
        Long order = orderOf50k();
        assertThatThrownBy(() -> orders.changeStatus(order, new OrderDtos.OrderStatusRequest("DELIVERED", null))).isInstanceOf(ApiException.class);
        orders.changeStatus(order, new OrderDtos.OrderStatusRequest("CONFIRMED", null));
        orders.changeStatus(order, new OrderDtos.OrderStatusRequest("IN_PRODUCTION", null));
        assertThat(orders.get(order).status()).isEqualTo("IN_PRODUCTION");
        assertThatThrownBy(() -> orders.changeStatus(order, new OrderDtos.OrderStatusRequest("CANCELLED", null))).isInstanceOf(ApiException.class);
        orders.changeStatus(order, new OrderDtos.OrderStatusRequest("CANCELLED", "El cliente desistió"));
        assertThatThrownBy(() -> payments.registerCustomerPayment(order, req("100"))).isInstanceOf(ApiException.class);
    }

    @Test
    void financeUserWithoutCustomerViewCannotSeeBalancesInOrders() {
        Long order = orderOf50k();
        data.as(data.operacionesId);
        var o = orders.get(order);
        assertThat(o.totalPaid()).isNull();
        assertThat(o.estimatedCost()).isNull();
    }
}
