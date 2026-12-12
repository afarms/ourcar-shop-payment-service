package com.ourcar.payment.payment.infrastructure.web;

import com.ourcar.payment.payment.core.exception.PaymentConflict;
import com.ourcar.payment.payment.core.exception.PaymentNotFound;
import com.ourcar.payment.payment.infrastructure.web.PaymentWebhookRestController.InvalidWebhookSignature;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
class PaymentErrorHandler extends ResponseEntityExceptionHandler {
    @ExceptionHandler(InvalidWebhookSignature.class)
    ProblemDetail unauthorized() { return problem(HttpStatus.UNAUTHORIZED, "INVALID_WEBHOOK_SIGNATURE"); }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail invalid() { return problem(HttpStatus.BAD_REQUEST, "INVALID_WEBHOOK_BODY"); }

    @ExceptionHandler(PaymentNotFound.class)
    ProblemDetail missing() { return problem(HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND"); }

    @ExceptionHandler(PaymentConflict.class)
    ProblemDetail conflict(PaymentConflict exception) { return problem(HttpStatus.CONFLICT, exception.getMessage()); }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail integrity() { return problem(HttpStatus.CONFLICT, "PAYMENT_INTEGRITY_CONFLICT"); }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ProblemDetail unavailable() { return problem(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_STORE_UNAVAILABLE"); }

    private ProblemDetail problem(HttpStatus status, String code) {
        var problem = ProblemDetail.forStatus(status);
        problem.setProperty("code", code);
        return problem;
    }
}
