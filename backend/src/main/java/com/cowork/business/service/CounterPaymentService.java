package com.cowork.business.service;

import com.cowork.business.exception.DomainException;
import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.entity.MembershipPass;
import com.cowork.dataaccess.entity.Payment;
import com.cowork.dataaccess.enums.BookingStatus;
import com.cowork.dataaccess.enums.PaymentMethod;
import com.cowork.dataaccess.enums.PaymentStatus;
import com.cowork.dataaccess.repository.PaymentRepository;
import com.cowork.dataaccess.repository.StaffRepository;
import com.cowork.dataaccess.valueobject.Money;
import com.cowork.dto.Actor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * FR-PAY-09, FR-OPS-05: lễ tân thu tiền tại quầy (tiền mặt, POS). Tiền đã cầm trên tay nên giao dịch ghi SUCCEEDED ngay,
 * rồi cập nhật đơn cùng transaction.
 */
@Service
@Transactional
public class CounterPaymentService {

    private final PaymentRepository payments;
    private final BookingService bookingService;
    private final MembershipService memberships;
    private final StaffRepository staff;
    private final AuditService audit;
    private final Clock clock;

    public CounterPaymentService(PaymentRepository payments, BookingService bookingService, MembershipService memberships,
                                 StaffRepository staff, AuditService audit, Clock clock) {
        this.payments = payments;
        this.bookingService = bookingService;
        this.memberships = memberships;
        this.staff = staff;
        this.audit = audit;
        this.clock = clock;
    }

    /** Thu cho đơn đang giữ chỗ (phải thu đủ tổng), phần chênh đổi chỗ, hoặc khoản phát sinh còn nợ. */
    public Booking collect(Long bookingId, PaymentMethod method, Money amount, Actor actor) {
        requireCounter(method);
        Booking booking = bookingService.get(bookingId, actor);
        boolean pendingChange = booking.getStatus() == BookingStatus.CONFIRMED && booking.hasPendingChange();
        Money due = pendingChange ? Money.vnd(booking.getPendingAmount()) : booking.getOutstanding();
        if (!due.isPositive()) {
            throw new DomainException("NOTHING_TO_PAY", "Đơn không có khoản cần thanh toán");
        }
        if (!amount.equals(due)) {
            throw new DomainException("AMOUNT_MISMATCH", "Số tiền cần thu là " + due.amount());
        }
        closeOpenGatewayPayments(bookingId);
        Payment payment = succeeded(method, amount, actor);
        payment.setBooking(booking);
        payments.save(payment);
        if (booking.getStatus() == BookingStatus.HELD || pendingChange) {
            bookingService.onPaymentSucceeded(bookingId, amount);
        } else {
            bookingService.settleOutstanding(bookingId, amount);
        }
        audit.record(actor, "COUNTER_PAYMENT", "booking", bookingId, null,
                Map.of("method", method.name(), "amount", amount.amount()), null);
        return bookingService.get(bookingId, actor);
    }

    /** membership.md Prompt 2: lễ tân bán gói tại quầy, kích hoạt ngay. */
    public MembershipPass sellPass(Long planId, Long customerId, PaymentMethod method, Actor actor) {
        requireCounter(method);
        MembershipPass pass = memberships.order(planId, customerId);
        Payment payment = succeeded(method, Money.vnd(pass.getPlan().getPrice()), actor);
        payment.setMembershipPass(pass);
        payments.save(payment);
        audit.record(actor, "MEMBERSHIP_SOLD", "membership_pass", pass.getId(), null,
                Map.of("method", method.name(), "amount", pass.getPlan().getPrice(), "customerId", customerId), null);
        return memberships.activate(pass.getId());
    }

    /** Khách đã mở giao dịch online nhưng lại trả tại quầy: giao dịch cũ chuyển UNCONFIRMED, tiền về sau sẽ được hoàn. */
    private void closeOpenGatewayPayments(Long bookingId) {
        payments.findByBookingId(bookingId).stream()
                .filter(p -> p.getStatus() == PaymentStatus.INITIATED || p.getStatus() == PaymentStatus.PENDING)
                .forEach(p -> p.setStatus(PaymentStatus.UNCONFIRMED));
    }

    private Payment succeeded(PaymentMethod method, Money amount, Actor actor) {
        LocalDateTime now = LocalDateTime.now(clock);
        Payment payment = new Payment();
        payment.setAmount(amount.amount());
        payment.setMethod(method);
        payment.setStatus(PaymentStatus.SUCCEEDED);
        payment.setIdempotencyKey("counter:" + UUID.randomUUID());
        payment.setReceivedBy(staff.getReferenceById(actor.id()));
        payment.setCreatedAt(now);
        payment.setCompletedAt(now);
        return payment;
    }

    private static void requireCounter(PaymentMethod method) {
        if (!method.isCounter()) {
            throw new DomainException("INVALID_PAYMENT_METHOD", "Thu tại quầy chỉ nhận CASH hoặc POS");
        }
    }
}
