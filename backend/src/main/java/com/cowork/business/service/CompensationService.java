package com.cowork.business.service;

import com.cowork.business.exception.DomainException;
import com.cowork.business.exception.NotFoundException;
import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.entity.Compensation;
import com.cowork.dataaccess.entity.Staff;
import com.cowork.dataaccess.entity.Ticket;
import com.cowork.dataaccess.entity.Voucher;
import com.cowork.dataaccess.enums.BookingStatus;
import com.cowork.dataaccess.enums.CompensationStatus;
import com.cowork.dataaccess.enums.CompensationType;
import com.cowork.dataaccess.enums.DiscountType;
import com.cowork.dataaccess.repository.CompensationRepository;
import com.cowork.dataaccess.repository.StaffRepository;
import com.cowork.dataaccess.repository.TicketRepository;
import com.cowork.dataaccess.repository.VoucherRepository;
import com.cowork.dataaccess.valueobject.Money;
import com.cowork.dataaccess.valueobject.TimeRange;
import com.cowork.dto.Actor;
import com.cowork.dto.ServiceDtos.CompensationRequest;
import com.cowork.dto.ServiceDtos.CompensationResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * UC18, BR-18: đền bù cho khách. Trong hạn mức ({@code staff.compensation_limit}; một cốc nước luôn trong hạn mức, Q9) thì
 * có hiệu lực ngay, vượt thì PENDING chờ quản lý duyệt.
 * <ul>
 *   <li>FREE_DRINK: cộng số cốc miễn phí cho đơn; VOUCHER: phát voucher số tiền; FREE_MINUTES: phát voucher phút miễn phí;</li>
 *   <li>REFUND: ghi yêu cầu hoàn tiền, không quá số khách đã trả.</li>
 * </ul>
 */
@Service
@Transactional
public class CompensationService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int VOUCHER_VALID_DAYS = 90;
    private static final int FREE_DRINK_LIMIT = 1;
    private static final Set<BookingStatus> NOT_COMPENSABLE = EnumSet.of(BookingStatus.HELD, BookingStatus.FAILED, BookingStatus.EXPIRED);

    private final CompensationRepository compensations;
    private final BookingService bookingService;
    private final TicketRepository tickets;
    private final StaffRepository staff;
    private final VoucherRepository vouchers;
    private final PricingService pricing;
    private final RefundService refunds;
    private final NotificationService notifications;
    private final AuditService audit;
    private final Clock clock;

    public CompensationService(CompensationRepository compensations, BookingService bookingService, TicketRepository tickets,
                               StaffRepository staff, VoucherRepository vouchers, PricingService pricing, RefundService refunds,
                               NotificationService notifications, AuditService audit, Clock clock) {
        this.compensations = compensations;
        this.bookingService = bookingService;
        this.tickets = tickets;
        this.staff = staff;
        this.vouchers = vouchers;
        this.pricing = pricing;
        this.refunds = refunds;
        this.notifications = notifications;
        this.audit = audit;
        this.clock = clock;
    }

    public CompensationResponse propose(CompensationRequest request, Actor actor) {
        Booking booking = bookingService.get(request.bookingId(), actor);
        if (NOT_COMPENSABLE.contains(booking.getStatus())) {
            throw new DomainException("INVALID_BOOKING_STATE", "Đơn đang " + booking.getStatus() + ", không đền bù được");
        }
        if (request.type() == CompensationType.REFUND && request.value() > booking.getPaidAmount()) {
            throw new DomainException("COMPENSATION_TOO_LARGE", "Không hoàn quá số khách đã trả (" + booking.getPaidAmount() + ")");
        }
        Ticket ticket = request.ticketId() == null ? null
                : tickets.findById(request.ticketId()).orElseThrow(() -> new NotFoundException("Ticket", request.ticketId()));
        Staff creator = staff.findById(actor.id()).orElseThrow(() -> new NotFoundException("Nhân viên", actor.id()));
        Compensation c = new Compensation(booking, ticket, request.type(), request.value(), null, creator, null);
        c.setReason(request.reason().trim());
        c.setCreatedAt(now());
        c.setStatus(CompensationStatus.PENDING);
        c = compensations.save(c);
        audit.record(actor, "COMPENSATION_PROPOSED", "compensation", c.getId(), null, describe(c), c.getReason());
        if (withinLimit(c, creator)) {
            apply(c, actor);
        }
        return CompensationResponse.from(c);
    }

    /** Quản lý duyệt khoản vượt hạn mức. */
    public CompensationResponse approve(Long id, Actor actor) {
        Compensation c = lockPending(id, actor);
        c.setApprovedBy(staff.getReferenceById(actor.id()));
        apply(c, actor);
        return CompensationResponse.from(c);
    }

    public CompensationResponse reject(Long id, String reason, Actor actor) {
        Compensation c = lockPending(id, actor);
        c.setStatus(CompensationStatus.REJECTED);
        c.setApprovedBy(staff.getReferenceById(actor.id()));
        c.setDecidedAt(now());
        audit.record(actor, "COMPENSATION_REJECTED", "compensation", id, null, describe(c), reason);
        return CompensationResponse.from(c);
    }

    @Transactional(readOnly = true)
    public List<CompensationResponse> list(Long branchId, CompensationStatus status, Actor actor) {
        BranchAccess.require(actor, branchId);
        Set<CompensationStatus> statuses = status == null ? EnumSet.allOf(CompensationStatus.class) : EnumSet.of(status);
        return compensations.findInBranch(branchId, statuses).stream().map(CompensationResponse::from).toList();
    }

    private void apply(Compensation c, Actor actor) {
        Booking booking = c.getBooking();
        LocalDateTime now = now();
        c.setStatus(CompensationStatus.APPROVED);
        c.setDecidedAt(now);
        String message = switch (c.getType()) {
            case FREE_DRINK -> "Bạn được tặng thêm " + c.getValue() + " đồ uống miễn phí.";
            case VOUCHER -> {
                c.setVoucher(issueVoucher(DiscountType.AMOUNT, c, now));
                yield "Bạn được tặng voucher " + c.getVoucher().getCode() + " trị giá " + c.getValue() + " VND.";
            }
            case FREE_MINUTES -> {
                c.setVoucher(issueVoucher(DiscountType.FREE_MINUTES, c, now));
                yield "Bạn được tặng " + c.getValue() + " phút miễn phí cho lần sau, mã " + c.getVoucher().getCode() + ".";
            }
            case REFUND -> {
                refunds.request(booking, Money.vnd(c.getValue()), "COMPENSATION", now);
                yield "Bạn được hoàn " + c.getValue() + " VND.";
            }
        };
        audit.record(actor, "COMPENSATION_APPROVED", "compensation", c.getId(), null, describe(c), c.getReason());
        notifications.compensated(booking, "Rất xin lỗi vì sự cố ở đơn " + booking.getCode() + ". " + message);
    }

    private Voucher issueVoucher(DiscountType type, Compensation c, LocalDateTime now) {
        Voucher voucher = new Voucher("DB" + randomCode(), "Đền bù đơn " + c.getBooking().getCode(), type, c.getValue(), now,
                now.plusDays(VOUCHER_VALID_DAYS));
        voucher.setTotalLimit(1);
        return vouchers.save(voucher);
    }

    /** Hạn mức tính theo tiền; phút miễn phí quy ra tiền theo giá của vị trí tại giờ bắt đầu đơn. */
    private boolean withinLimit(Compensation c, Staff creator) {
        Booking booking = c.getBooking();
        return switch (c.getType()) {
            case FREE_DRINK -> c.getValue() <= FREE_DRINK_LIMIT;
            case VOUCHER, REFUND -> c.getValue() <= creator.getCompensationLimit();
            case FREE_MINUTES -> {
                LocalDateTime start = booking.getPeriod().startAt();
                Money worth = pricing.quote(booking.getResource().getType(), new TimeRange(start, start.plusMinutes(c.getValue()))).total();
                yield worth.amount() <= creator.getCompensationLimit();
            }
        };
    }

    private Compensation lockPending(Long id, Actor actor) {
        Compensation c = compensations.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("Đền bù", id));
        BranchAccess.require(actor, c.getBooking().getResource());
        if (c.getStatus() != CompensationStatus.PENDING) {
            throw new DomainException("INVALID_COMPENSATION_STATE", "Khoản đền bù đã " + c.getStatus());
        }
        return c;
    }

    private static Map<String, Object> describe(Compensation c) {
        return Map.of("type", c.getType().name(), "value", c.getValue(), "status", c.getStatus().name(), "bookingId", c.getBooking().getId());
    }

    private static String randomCode() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            sb.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        }
        return sb.toString();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
