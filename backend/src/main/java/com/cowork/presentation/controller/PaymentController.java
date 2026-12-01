package com.cowork.presentation.controller;

import com.cowork.business.service.CounterPaymentService;
import com.cowork.business.service.PaymentService;
import com.cowork.dataaccess.valueobject.Money;
import com.cowork.dto.BookingDtos.BookingResponse;
import com.cowork.dto.PaymentDtos.CounterPaymentRequest;
import com.cowork.dto.PaymentDtos.InitiatePaymentRequest;
import com.cowork.dto.PaymentDtos.PaymentResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PaymentController {

    static final String SIGNATURE_HEADER = "X-Signature";

    private final PaymentService paymentService;
    private final CounterPaymentService counterPaymentService;
    private final PaymentWebhookHandler webhookHandler;

    PaymentController(PaymentService paymentService, CounterPaymentService counterPaymentService, PaymentWebhookHandler webhookHandler) {
        this.paymentService = paymentService;
        this.counterPaymentService = counterPaymentService;
        this.webhookHandler = webhookHandler;
    }

    @PostMapping("/api/bookings/{bookingId}/payments")
    @ResponseStatus(HttpStatus.CREATED)
    PaymentResponse initiate(@PathVariable Long bookingId, @Valid @RequestBody InitiatePaymentRequest request) {
        return PaymentResponse.from(paymentService.initiate(bookingId, request.method()));
    }

    /** FR-PAY-09: lễ tân thu tiền mặt / POS. */
    @PostMapping("/api/bookings/{bookingId}/counter-payments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.FRONT_DESK)
    BookingResponse collect(@PathVariable Long bookingId, @Valid @RequestBody CounterPaymentRequest request,
                            @AuthenticationPrincipal Jwt jwt) {
        return BookingResponse.from(counterPaymentService.collect(bookingId, request.method(), Money.vnd(request.amount()),
                Roles.actorOf(jwt)));
    }

    /** Endpoint cổng thanh toán gọi về. Body nhận nguyên văn để kiểm tra chữ ký trước khi parse. */
    @PostMapping("/api/payments/webhook")
    PaymentResponse webhook(@RequestBody String rawBody,
                            @RequestHeader(name = SIGNATURE_HEADER, required = false) String signature) {
        return PaymentResponse.from(webhookHandler.handle(rawBody, signature));
    }
}
