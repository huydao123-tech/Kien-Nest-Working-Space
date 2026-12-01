package com.cowork.business.service;

import com.cowork.business.exception.ConflictException;
import com.cowork.business.exception.DomainException;
import com.cowork.business.exception.NotFoundException;
import com.cowork.config.PaymentProperties;
import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.entity.MembershipPass;
import com.cowork.dataaccess.entity.Payment;
import com.cowork.dataaccess.enums.BookingStatus;
import com.cowork.dataaccess.enums.MembershipPassStatus;
import com.cowork.dataaccess.enums.PaymentMethod;
import com.cowork.dataaccess.enums.PaymentStatus;
import com.cowork.dataaccess.integration.PaymentGateway.CheckoutSession;
import com.cowork.dataaccess.integration.PaymentGateway.Transaction;
import com.cowork.dataaccess.integration.PaymentGateway;
import com.cowork.dataaccess.repository.PaymentRepository;
import com.cowork.dataaccess.valueobject.Money;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Giao dịch thanh toán — xem State Diagram 3.3 trong docs/diagrams.md.
 *
 * <p>Gọi cổng thanh toán (qua mạng) luôn nằm ngoài transaction (thanh-toan.md): transaction 1 ghi giao dịch INITIATED kèm
 * khóa chống trùng → gọi cổng → transaction 2 ghi mã giao dịch của cổng. Cổng lỗi giữa chừng thì giao dịch nằm lại ở
 * INITIATED, lần bấm sau dùng lại đúng khóa cũ nên cổng không tạo giao dịch thứ hai (FR-PAY-02).
 */
@Service
@Transactional
public class PaymentService {

    private static final Set<PaymentStatus> OPEN = EnumSet.of(PaymentStatus.INITIATED, PaymentStatus.PENDING);
    private static final Set<PaymentStatus> AWAITING_RESULT = EnumSet.of(PaymentStatus.PENDING, PaymentStatus.UNCONFIRMED);
    private static final Set<BookingStatus> EXTRAS = EnumSet.of(BookingStatus.CONFIRMED, BookingStatus.CHECKED_IN,
            BookingStatus.OVERSTAY, BookingStatus.CHECKED_OUT);

    private final PaymentRepository payments;
    private final PaymentGateway gateway;
    private final BookingService bookingService;
    private final MembershipService memberships;
    private final PaymentProperties properties;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public PaymentService(PaymentRepository payments, PaymentGateway gateway, BookingService bookingService,
                          MembershipService memberships, PaymentProperties properties, TransactionTemplate transaction,
                          Clock clock) {
        this.payments = payments;
        this.gateway = gateway;
        this.bookingService = bookingService;
        this.memberships = memberships;
        this.properties = properties;
        this.transaction = transaction;
        this.clock = clock;
    }

    /** Giao dịch đã ghi ở transaction 1 và thông tin cần gửi cho cổng. */
    private record Checkout(Payment payment, String description, LocalDateTime expiresAt) {
    }

    /**
     * UC04 bước 1–2: thanh toán đơn đang giữ chỗ (HELD), phần chênh của yêu cầu đổi chỗ đang chờ (đơn CONFIRMED,
     * booking.md Prompt 2), hoặc khoản phát sinh còn nợ (FR-CHK-07). Gọi lại khi đã có giao dịch đang mở đúng số tiền thì
     * trả về giao dịch đó; giao dịch đang mở khác số tiền chuyển UNCONFIRMED — tiền về sau đó sẽ được hoàn.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Payment initiate(Long bookingId, PaymentMethod method) {
        requireOnline(method);
        return checkout(transaction.execute(status -> prepareForBooking(bookingId, method)));
    }

    /** membership.md Prompt 2: thanh toán gói thành viên đang chờ (PENDING_PAYMENT). */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Payment initiateForPass(Long passId, Long customerId, PaymentMethod method) {
        requireOnline(method);
        return checkout(transaction.execute(status -> prepareForPass(passId, customerId, method)));
    }

    private Payment checkout(Checkout checkout) {
        Payment payment = checkout.payment();
        if (payment.getStatus() != PaymentStatus.INITIATED) {
            return payment;
        }
        CheckoutSession session = gateway.createCheckout(payment.getIdempotencyKey(), Money.vnd(payment.getAmount()),
                checkout.description(), checkout.expiresAt());
        return transaction.execute(status -> {
            payment.setGatewayTransactionId(session.gatewayTransactionId());
            payment.setCheckoutUrl(session.checkoutUrl());
            payment.setStatus(PaymentStatus.PENDING);
            return payments.save(payment);
        });
    }

    private Checkout prepareForBooking(Long bookingId, PaymentMethod method) {
        Booking booking = bookingService.get(bookingId);
        Money amount;
        LocalDateTime expiresAt;
        if (booking.getStatus() == BookingStatus.HELD) {
            amount = booking.getOutstanding();
            expiresAt = booking.getHoldExpiresAt();
        } else if (booking.getStatus() == BookingStatus.CONFIRMED && booking.hasPendingChange()) {
            amount = Money.vnd(booking.getPendingAmount());
            expiresAt = booking.getPendingExpiresAt();
        } else if (EXTRAS.contains(booking.getStatus()) && booking.getOutstanding().isPositive()) {
            amount = booking.getOutstanding();
            expiresAt = now().plus(properties.extraPaymentTtl());
        } else {
            throw new ConflictException("BOOKING_NOT_PAYABLE", "Đơn đang ở trạng thái " + booking.getStatus()
                    + " và không có khoản cần thanh toán");
        }
        Payment open = reuseOpen(payments.findByBookingId(bookingId), amount);
        if (open == null) {
            if (!amount.isPositive()) {
                throw new DomainException("NOTHING_TO_PAY", "Đơn không có khoản cần thanh toán");
            }
            // Id tự tăng chỉ có sau khi lưu, nên phần sau dấu ":" của khóa là một chuỗi ngẫu nhiên.
            open = newPayment(amount, method, bookingId + ":" + UUID.randomUUID());
            open.setBooking(booking);
            open = payments.save(open);
        }
        return new Checkout(open, "Thanh toan don " + booking.getCode(), expiresAt);
    }

    private Checkout prepareForPass(Long passId, Long customerId, PaymentMethod method) {
        MembershipPass pass = memberships.pass(passId);
        if (!pass.getCustomer().getId().equals(customerId)) {
            throw new NotFoundException("Gói thành viên", passId);
        }
        if (pass.getStatus() != MembershipPassStatus.PENDING_PAYMENT) {
            throw new ConflictException("MEMBERSHIP_NOT_PAYABLE", "Gói đang ở trạng thái " + pass.getStatus());
        }
        Money amount = Money.vnd(pass.getPlan().getPrice());
        Payment open = reuseOpen(payments.findByMembershipPassId(passId), amount);
        if (open == null) {
            open = newPayment(amount, method, "pass-" + passId + ":" + UUID.randomUUID());
            open.setMembershipPass(pass);
            open = payments.save(open);
        }
        return new Checkout(open, "Mua goi thanh vien " + passId, now().plus(properties.extraPaymentTtl()));
    }

    /** Giao dịch đang mở đúng số tiền để dùng lại; giao dịch đang mở khác số tiền chuyển UNCONFIRMED. Không có → null. */
    private Payment reuseOpen(List<Payment> existing, Money amount) {
        for (Payment payment : existing) {
            if (!OPEN.contains(payment.getStatus())) {
                continue;
            }
            if (payment.getAmount() == amount.amount()) {
                return payment;
            }
            payment.setStatus(PaymentStatus.UNCONFIRMED);
            // Ghi ngay để chỉ mục "mỗi đơn một giao dịch đang mở" không chặn giao dịch mới.
            payments.saveAndFlush(payment);
        }
        return null;
    }

    private Payment newPayment(Money amount, PaymentMethod method, String idempotencyKey) {
        Payment payment = new Payment();
        payment.setAmount(amount.amount());
        payment.setMethod(method);
        payment.setStatus(PaymentStatus.INITIATED);
        payment.setIdempotencyKey(idempotencyKey);
        payment.setCreatedAt(now());
        return payment;
    }

    /**
     * UC04 bước 4–6: xử lý kết quả đã được xác thực chữ ký từ cổng, rồi cập nhật đơn đặt chỗ.
     * Lưu giao dịch và cập nhật đơn nằm chung một transaction: một bên lỗi thì cả hai cùng hủy,
     * cổng sẽ gửi lại webhook. Webhook trùng lặp bị bỏ qua.
     */
    public Payment handleGatewayResult(String gatewayTransactionId, boolean success, Money reportedAmount) {
        Payment payment = payments.findByGatewayTransactionId(gatewayTransactionId)
                .orElseThrow(() -> new NotFoundException("Giao dịch", gatewayTransactionId));
        if (payment.getStatus() == (success ? PaymentStatus.SUCCEEDED : PaymentStatus.FAILED)) {
            return payment;
        }
        requireAwaitingResult(payment);
        if (success && reportedAmount.amount() != payment.getAmount()) {
            throw new DomainException("AMOUNT_MISMATCH",
                    "Cổng báo số tiền " + reportedAmount.amount() + " khác " + payment.getAmount());
        }
        applyResult(payment, success);
        return payment;
    }

    private void applyResult(Payment payment, boolean success) {
        payment.setStatus(success ? PaymentStatus.SUCCEEDED : PaymentStatus.FAILED);
        payment.setCompletedAt(now());
        payments.save(payment);
        if (payment.getMembershipPass() != null) {
            if (success) {
                memberships.activate(payment.getMembershipPass().getId());
            }
            return;
        }
        Long bookingId = payment.getBooking().getId();
        if (success) {
            bookingService.onPaymentSucceeded(bookingId, Money.vnd(payment.getAmount()));
        } else {
            bookingService.onPaymentFailed(bookingId);
        }
    }

    // ------------------------------------------------------------------
    // Đối soát (UC25, FR-PAY-06)
    // ------------------------------------------------------------------

    /** Giao dịch đã quá lâu chưa có kết quả (webhook không về). */
    @Transactional(readOnly = true)
    public List<Long> findUnsettledIds() {
        return payments.findUnsettledIds(now().minus(properties.reconcileAfter()));
    }

    /** Chủ động hỏi cổng rồi áp dụng kết quả. Gọi cổng ngoài transaction; webhook về cùng lúc thì chỉ một bên thành công. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void reconcile(Long paymentId) {
        String key = transaction.execute(status -> payments.findById(paymentId).map(Payment::getIdempotencyKey)
                .orElseThrow(() -> new NotFoundException("Giao dịch", paymentId)));
        Transaction result = gateway.query(key);
        transaction.executeWithoutResult(status -> applyReconciliation(paymentId, result));
    }

    private void applyReconciliation(Long paymentId, Transaction result) {
        Payment payment = payments.findByIdForUpdate(paymentId).orElseThrow(() -> new NotFoundException("Giao dịch", paymentId));
        if (payment.getStatus() == PaymentStatus.SUCCEEDED || payment.getStatus() == PaymentStatus.FAILED) {
            return;
        }
        if (payment.getGatewayTransactionId() == null && result.gatewayTransactionId() != null) {
            payment.setGatewayTransactionId(result.gatewayTransactionId());
            payment.setCheckoutUrl(result.checkoutUrl());
        }
        switch (result.state()) {
            case PAID -> {
                if (result.amount() != payment.getAmount()) {
                    throw new DomainException("AMOUNT_MISMATCH",
                            "Đối soát: cổng báo " + result.amount() + " khác " + payment.getAmount());
                }
                applyResult(payment, true);
            }
            case FAILED -> applyResult(payment, false);
            case PENDING -> payment.setStatus(PaymentStatus.UNCONFIRMED);
            case UNKNOWN -> {
                if (payment.getCreatedAt().isBefore(now().minus(properties.reconcileGiveUp()))) {
                    applyResult(payment, false);
                }
            }
        }
    }

    private static void requireOnline(PaymentMethod method) {
        if (method.isCounter()) {
            throw new DomainException("INVALID_PAYMENT_METHOD", "Tiền mặt và POS chỉ dùng khi thu tại quầy");
        }
    }

    private static void requireAwaitingResult(Payment payment) {
        if (!AWAITING_RESULT.contains(payment.getStatus())) {
            throw new DomainException("INVALID_PAYMENT_STATE", "Giao dịch đang ở trạng thái " + payment.getStatus());
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
