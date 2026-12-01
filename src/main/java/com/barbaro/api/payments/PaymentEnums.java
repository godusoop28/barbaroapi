package com.barbaro.api.payments;

public final class PaymentEnums {
    private PaymentEnums() {}

    public enum Method { TRANSFER, CASH, CARD, CHECK, OTHER }

    /** Anticipo, abono parcial o liquidación (se determina automáticamente según el saldo). */
    public enum Kind { ADVANCE, PARTIAL, SETTLEMENT }

    public enum Status { VALID, VOIDED }
}
