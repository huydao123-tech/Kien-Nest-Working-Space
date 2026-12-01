package com.cowork.presentation.controller;

import com.cowork.business.service.CounterPaymentService;
import com.cowork.business.service.MembershipService;
import com.cowork.business.service.PaymentService;
import com.cowork.dto.Actor;
import com.cowork.dto.CommerceDtos.BuyPassRequest;
import com.cowork.dto.CommerceDtos.MembershipPlanDetail;
import com.cowork.dto.CommerceDtos.MembershipSummary;
import com.cowork.dto.CommerceDtos.SellPassRequest;
import com.cowork.dto.PaymentDtos.InitiatePaymentRequest;
import com.cowork.dto.PaymentDtos.PaymentResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** membership.md Prompt 2: khách mua gói online, lễ tân bán gói tại quầy. */
@RestController
@RequestMapping("/api")
class MembershipController {

    private final MembershipService memberships;
    private final PaymentService payments;
    private final CounterPaymentService counterPayments;

    MembershipController(MembershipService memberships, PaymentService payments, CounterPaymentService counterPayments) {
        this.memberships = memberships;
        this.payments = payments;
        this.counterPayments = counterPayments;
    }

    /** Gói đang bán (công khai). */
    @GetMapping("/membership-plans")
    List<MembershipPlanDetail> onSale() {
        return memberships.listOnSale();
    }

    /** Tạo gói chờ thanh toán và mở giao dịch; trả xong gói mới kích hoạt. */
    @PostMapping("/me/memberships")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.CUSTOMER)
    PaymentResponse buy(@Valid @RequestBody BuyPassRequest request, @AuthenticationPrincipal Jwt jwt) {
        Actor actor = Roles.actorOf(jwt);
        Long passId = memberships.order(request.planId(), actor.id()).getId();
        return PaymentResponse.from(payments.initiateForPass(passId, actor.id(), request.method()));
    }

    /** Thanh toán lại gói đang chờ (lần trước lỗi hoặc bỏ dở). */
    @PostMapping("/me/memberships/{passId}/payments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.CUSTOMER)
    PaymentResponse payAgain(@PathVariable Long passId, @Valid @RequestBody InitiatePaymentRequest request, @AuthenticationPrincipal Jwt jwt) {
        return PaymentResponse.from(payments.initiateForPass(passId, Roles.actorOf(jwt).id(), request.method()));
    }

    /** Lễ tân bán gói, thu tiền mặt / POS, kích hoạt ngay. */
    @PostMapping("/customers/{customerId}/memberships")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.FRONT_DESK)
    MembershipSummary sell(@PathVariable Long customerId, @Valid @RequestBody SellPassRequest request, @AuthenticationPrincipal Jwt jwt) {
        counterPayments.sellPass(request.planId(), customerId, request.method(), Roles.actorOf(jwt));
        return memberships.summaryOf(customerId);
    }
}
