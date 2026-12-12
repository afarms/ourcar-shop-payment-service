package com.ourcar.payment.payment.core.exception;

public final class PaymentConflict extends RuntimeException {
    public PaymentConflict(String code) { super(code); }
}
