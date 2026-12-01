package com.cowork.business.service;

import com.cowork.business.exception.ConflictException;
import com.cowork.business.exception.DomainException;
import com.cowork.business.exception.NotFoundException;
import com.cowork.config.PaymentProperties;
import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.entity.Branch;
import com.cowork.dataaccess.entity.Payment;
import com.cowork.dataaccess.entity.Refund;
import com.cowork.dataaccess.enums.BookingStatus;
import com.cowork.dataaccess.enums.PaymentStatus;
import com.cowork.dataaccess.enums.RefundStatus;
import com.cowork.dataaccess.enums.StaffRole;
import com.cowork.dataaccess.repository.PaymentRepository;
import com.cowork.dataaccess.repository.RefundRepository;
import com.cowork.dataaccess.valueobject.Money;
import com.cowork.dto.Actor;
import com.cowork.dto.RefundDtos.RefundResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * UC06, UC25: ghi yêu cầu hoàn tiền ({@code refund}, trạng thái REQUESTED) vào giao dịch đã thanh toán thành công của đơn;
 * nhân viên xác nhận đã hoàn xong thì báo cho khách (FR-NOTI-04, ticket notification.md).
 * Tiền trả qua cổng được hoàn tự động ({@link RefundProcessingService} gọi {@link #begin} → cổng → {@link #succeed} /
 * {@link #fail}); tiền thu tại quầy thì nhân viên hoàn tay rồi {@link #complete}.
 */
@Service
@Transactional
public class RefundService {

    /** Tiền về trễ, khách còn được chọn chỗ tương đương (BR-11): chưa hoàn ngay. */
    public static final String LATE_PAYMENT = "LATE_PAYMENT";
    /** Tiền về trễ, không còn cách nào khác ngoài hoàn tiền. */
    public static final String LATE_PAYMENT_FINAL = "LATE_PAYMENT_FINAL";

    private static final Logger log = LoggerFactory.getLogger(RefundService.class);
    private static final int MAX_ERROR_LENGTH = 500;

    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final NotificationService notifications;
    private final AuditService audit;
    private final PaymentProperties properties;
    private final Clock clock;

    public RefundService(PaymentRepository payments, RefundRepository refunds, NotificationService notifications,
                         AuditService audit, PaymentProperties properties, Clock clock) {
        this.payments = payments;
        this.refunds = refunds;
        this.notifications = notifications;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Ghi yêu cầu hoàn {@code amount} cho đơn; số tiền 0 thì bỏ qua. Đơn trả nhiều lần (bù chênh lệch, khoản phát sinh)
     * thì chia số hoàn vào từng giao dịch, mới nhất trước, không giao dịch nào hoàn quá số đã trả.
     * Trả về yêu cầu đầu tiên, rỗng nếu không ghi gì.
     */
    public Optional<Refund> request(Booking booking, Money amount, String reason, LocalDateTime now) {
        if (!amount.isPositive()) {
            return Optional.empty();
        }
        List<Payment> paid = payments.findByBookingId(booking.getId()).stream()
                .filter(p -> p.getStatus() == PaymentStatus.SUCCEEDED)
                .sorted(Comparator.comparing(Payment::getId).reversed())
                .toList();
        long remaining = amount.amount();
        Refund first = null;
        for (Payment payment : paid) {
            long refundable = payment.getAmount() - refunds.sumActiveByPayment(payment.getId());
            long part = Math.min(remaining, refundable);
            if (part <= 0) {
                continue;
            }
            Refund refund = new Refund(payment, part, reason);
            refund.setRequestedAt(now);
            Refund saved = refunds.save(refund);
            first = first == null ? saved : first;
            remaining -= part;
        }
        if (remaining > 0) {
            // Đơn cũ nhận tiền không qua bảng payment — không có giao dịch để ghi hoàn, nhân viên xử lý tay.
            log.warn("Đơn {} còn {} VND cần hoàn nhưng không có giao dịch thành công để ghi refund", booking.getCode(), remaining);
        }
        return Optional.ofNullable(first);
    }

    public Duration relocateWindow() {
        return properties.relocateWindow();
    }

    /** BR-11: khách đã chọn chỗ khác nên hủy các yêu cầu hoàn do tiền về trễ. Đã gửi sang cổng rồi thì không hủy được nữa. */
    public void cancelLatePaymentRefund(Booking booking) {
        for (Refund listed : refunds.findByPaymentBookingIdOrderByIdAsc(booking.getId())) {
            if (!LATE_PAYMENT.equals(listed.getReason())) {
                continue;
            }
            Refund refund = lock(listed.getId());
            if (refund.getStatus() != RefundStatus.REQUESTED) {
                throw new ConflictException("REFUND_IN_PROGRESS", "Tiền đang được hoàn, không chọn chỗ khác được nữa");
            }
            refund.setStatus(RefundStatus.CANCELLED);
        }
    }

    // ------------------------------------------------------------------
    // Hoàn tự động qua cổng (FR-PAY-08)
    // ------------------------------------------------------------------

    /** Dữ liệu cần để gọi API hoàn tiền; khóa chống trùng cố định theo yêu cầu nên gọi lại không hoàn lần hai. */
    public record RefundCommand(Long refundId, String idempotencyKey, String gatewayTransactionId, Money amount) {
    }

    @Transactional(readOnly = true)
    public List<Long> findProcessableIds() {
        return refunds.findProcessableIds(now().minus(properties.refundStuckAfter()));
    }

    /** Nhận xử lý một yêu cầu: khóa dòng, REQUESTED → PROCESSING. Người khác đã nhận, đã xong hoặc chưa tới lúc hoàn → rỗng. */
    public Optional<RefundCommand> begin(Long refundId) {
        Refund refund = lock(refundId);
        LocalDateTime now = now();
        boolean waitingForChoice = LATE_PAYMENT.equals(refund.getReason())
                && now.isBefore(refund.getRequestedAt().plus(properties.relocateWindow()));
        boolean ready = refund.getStatus() == RefundStatus.REQUESTED && !waitingForChoice;
        boolean stuck = refund.getStatus() == RefundStatus.PROCESSING
                && refund.getProcessingAt().isBefore(now.minus(properties.refundStuckAfter()));
        if (!ready && !stuck) {
            return Optional.empty();
        }
        refund.setStatus(RefundStatus.PROCESSING);
        refund.setProcessingAt(now);
        refund.setAttempts(refund.getAttempts() + 1);
        return Optional.of(new RefundCommand(refundId, "refund-" + refundId, refund.getPayment().getGatewayTransactionId(),
                Money.vnd(refund.getAmount())));
    }

    /** Cổng đã hoàn xong. */
    public void succeed(Long refundId, String gatewayRefundId) {
        Refund refund = lock(refundId);
        if (refund.getStatus() != RefundStatus.PROCESSING) {
            return;
        }
        refund.setGatewayRefundId(gatewayRefundId);
        refund.setLastError(null);
        finish(refund);
    }

    /** Cổng báo lỗi / timeout: chờ lượt sau; quá số lần cho phép thì FAILED và báo quản lý. */
    public void fail(Long refundId, String error) {
        Refund refund = lock(refundId);
        if (refund.getStatus() != RefundStatus.PROCESSING) {
            return;
        }
        String message = String.valueOf(error);
        refund.setLastError(message.length() > MAX_ERROR_LENGTH ? message.substring(0, MAX_ERROR_LENGTH) : message);
        if (refund.getAttempts() < properties.refundMaxAttempts()) {
            refund.setStatus(RefundStatus.REQUESTED);
            return;
        }
        refund.setStatus(RefundStatus.FAILED);
        Booking booking = refund.getPayment().getBooking();
        Branch branch = BranchAccess.branchOf(booking.getResource());
        notifications.alertStaff(branch == null ? null : branch.getId(), List.of(StaffRole.MANAGER, StaffRole.ADMIN), booking,
                "Hoàn tiền thất bại " + refund.getAttempts() + " lần: đơn " + booking.getCode() + ", " + refund.getAmount()
                        + " VND. Lỗi: " + refund.getLastError());
    }

    /** Quản lý cho hệ thống thử hoàn lại yêu cầu đã FAILED. */
    public RefundResponse retry(Long refundId, Actor actor) {
        Refund refund = lockFor(refundId, actor);
        if (refund.getStatus() != RefundStatus.FAILED) {
            throw new DomainException("INVALID_REFUND_STATE", "Chỉ thử lại được yêu cầu FAILED, yêu cầu này đang " + refund.getStatus());
        }
        refund.setStatus(RefundStatus.REQUESTED);
        refund.setAttempts(0);
        audit.record(actor, "REFUND_RETRIED", "refund", refundId, null, Map.of("amount", refund.getAmount()), null);
        return RefundResponse.from(refund);
    }

    /** Danh sách yêu cầu hoàn theo trạng thái, cũ nhất trước — nhân viên xem các khoản đang chờ hoàn (REQUESTED). */
    @Transactional(readOnly = true)
    public List<RefundResponse> list(RefundStatus status, Actor actor) {
        return refunds.findWithBookingByStatus(status).stream()
                .filter(r -> actor.branchId() == null || isInBranch(r, actor.branchId()))
                .map(RefundResponse::from).toList();
    }

    /**
     * FR-NOTI-04: nhân viên xác nhận đã hoàn tay cho khách: REQUESTED / FAILED → REFUNDED, ghi thời điểm xong, nhắn tin cho khách.
     * Yêu cầu đang PROCESSING (đã gửi sang cổng) thì không cho hoàn tay để tránh hoàn hai lần.
     * Khóa dòng refund trước khi kiểm tra trạng thái nên bấm hai lần (hoặc hai người cùng bấm) chỉ gửi một tin.
     */
    public RefundResponse complete(Long refundId, Actor actor) {
        Refund refund = lockFor(refundId, actor);
        if (refund.getStatus() != RefundStatus.REQUESTED && refund.getStatus() != RefundStatus.FAILED) {
            throw new DomainException("INVALID_REFUND_STATE",
                    "Chỉ xác nhận được yêu cầu đang chờ hoàn (REQUESTED, FAILED), yêu cầu này đang " + refund.getStatus());
        }
        audit.record(actor, "REFUND_COMPLETED", "refund", refundId, Map.of("status", refund.getStatus().name()),
                Map.of("status", RefundStatus.REFUNDED.name(), "amount", refund.getAmount()), null);
        return RefundResponse.from(finish(refund));
    }

    /** Ghi đã hoàn xong, báo khách; đơn chờ hoàn mà không còn yêu cầu nào dở thì chuyển REFUNDED. */
    private Refund finish(Refund refund) {
        LocalDateTime now = now();
        refund.setStatus(RefundStatus.REFUNDED);
        refund.setCompletedAt(now);
        Refund saved = refunds.save(refund);
        Booking booking = saved.getPayment().getBooking();
        boolean allDone = refunds.findByPaymentBookingIdOrderByIdAsc(booking.getId()).stream()
                .allMatch(r -> r.getStatus() == RefundStatus.REFUNDED || r.getStatus() == RefundStatus.CANCELLED);
        if (booking.getStatus() == BookingStatus.REFUND_PENDING && allDone) {
            BookingService.changeStatus(booking, BookingStatus.REFUNDED, now);
        }
        notifications.refundCompleted(booking, Money.vnd(saved.getAmount()));
        return saved;
    }

    private static boolean isInBranch(Refund refund, Long branchId) {
        Branch branch = BranchAccess.branchOf(refund.getPayment().getBooking().getResource());
        return branch != null && branch.getId().equals(branchId);
    }

    private Refund lockFor(Long refundId, Actor actor) {
        Refund refund = lock(refundId);
        BranchAccess.require(actor, refund.getPayment().getBooking().getResource());
        return refund;
    }

    private Refund lock(Long refundId) {
        return refunds.findByIdForUpdate(refundId).orElseThrow(() -> new NotFoundException("Yêu cầu hoàn tiền", refundId));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
