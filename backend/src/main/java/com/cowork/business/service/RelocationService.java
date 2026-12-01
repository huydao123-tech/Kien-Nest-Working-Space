package com.cowork.business.service;

import com.cowork.business.exception.ConflictException;
import com.cowork.business.exception.DomainException;
import com.cowork.business.exception.NotFoundException;
import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.entity.BookingCharge;
import com.cowork.dataaccess.entity.Branch;
import com.cowork.dataaccess.entity.SpaceResource;
import com.cowork.dataaccess.enums.BookingStatus;
import com.cowork.dataaccess.enums.ChargeType;
import com.cowork.dataaccess.repository.BookingRepository;
import com.cowork.dataaccess.repository.SpaceResourceRepository;
import com.cowork.dataaccess.valueobject.Money;
import com.cowork.dataaccess.valueobject.TimeRange;
import com.cowork.dto.Actor;
import com.cowork.dto.AvailabilityDtos.AvailableResource;
import com.cowork.dto.BookingDtos.SwapRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Chuyển đơn sang vị trí khác:
 * <ul>
 *   <li>UC15, BR-08: quầy đổi chỗ (Swap / Upgrade) cho đơn đang hiệu lực;</li>
 *   <li>UC25, BR-11: tiền về trễ mà chỗ đã bị chiếm, khách chọn chỗ tương đương;</li>
 *   <li>FR-CHK-05: gợi ý chỗ tương đương khi không gia hạn được.</li>
 * </ul>
 */
@Service
@Transactional
public class RelocationService {

    private final BookingService bookingService;
    private final BookingRepository bookings;
    private final SpaceResourceRepository resources;
    private final ResourceService resourceService;
    private final AvailabilityService availability;
    private final PricingService pricing;
    private final AddonService addons;
    private final RefundService refunds;
    private final InvoiceService invoices;
    private final NotificationService notifications;
    private final AuditService audit;
    private final Clock clock;

    public RelocationService(BookingService bookingService, BookingRepository bookings, SpaceResourceRepository resources,
                             ResourceService resourceService, AvailabilityService availability, PricingService pricing,
                             AddonService addons, RefundService refunds, InvoiceService invoices,
                             NotificationService notifications, AuditService audit, Clock clock) {
        this.bookingService = bookingService;
        this.bookings = bookings;
        this.resources = resources;
        this.resourceService = resourceService;
        this.availability = availability;
        this.pricing = pricing;
        this.addons = addons;
        this.refunds = refunds;
        this.invoices = invoices;
        this.notifications = notifications;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * Vị trí cùng loại, cùng chi nhánh còn trống cho đơn. {@code untilAt}: giờ kết thúc mong muốn (gia hạn);
     * rỗng = đúng giờ của đơn. Đơn đang ngồi thì chỉ xét phần còn lại từ bây giờ.
     */
    @Transactional(readOnly = true)
    public List<AvailableResource> alternatives(Long bookingId, LocalDateTime untilAt, Actor actor) {
        Booking booking = bookingService.get(bookingId, actor);
        LocalDateTime now = now();
        LocalDateTime start = booking.getPeriod().startAt().isBefore(now) ? now : booking.getPeriod().startAt();
        LocalDateTime end = untilAt == null ? booking.getPeriod().endAt() : untilAt;
        if (!end.isAfter(start)) {
            return List.of();
        }
        return availability.equivalents(booking.getResource(), new TimeRange(start, end), booking.getPartySize());
    }

    /**
     * FR-OPS-04: đổi sang vị trí khác, giữ nguyên khung giờ. Khách yêu cầu: thu chênh lệch nếu chỗ mới đắt hơn, không hoàn
     * nếu rẻ hơn; lỗi do trung tâm: miễn phí. Đơn đang ngồi chỉ tính chênh lệch phần thời gian còn lại.
     *
     * <p>Khóa cả vị trí cũ và mới theo id tăng dần: hai lễ tân đổi chéo (A→B và B→A) luôn khóa cùng thứ tự nên không deadlock.
     */
    public Booking swap(Long bookingId, SwapRequest request, Actor actor) {
        Booking booking = bookingService.get(bookingId, actor);
        BookingService.requireStatus(booking, Set.of(BookingStatus.CONFIRMED, BookingStatus.CHECKED_IN), "đổi chỗ");
        if (booking.hasPendingChange()) {
            throw new ConflictException("RESCHEDULE_PAYMENT_PENDING", "Đơn đang có yêu cầu đổi chỗ chờ thanh toán");
        }
        SpaceResource old = booking.getResource();
        if (old.getId().equals(request.resourceId())) {
            throw new DomainException("RESCHEDULE_SAME_SLOT", "Vị trí mới trùng với hiện tại");
        }
        Long oldId = old.getId();
        SpaceResource first = lock(Math.min(oldId, request.resourceId()));
        SpaceResource second = lock(Math.max(oldId, request.resourceId()));
        SpaceResource target = first.getId().equals(oldId) ? second : first;
        BranchAccess.require(actor, target);
        resourceService.requireBookable(target, booking.getPartySize());

        LocalDateTime now = now();
        TimeRange period = booking.getPeriod();
        boolean seated = booking.getStatus() == BookingStatus.CHECKED_IN;
        LocalDateTime from = seated && now.isAfter(period.startAt()) ? now : period.startAt();
        if (!period.endAt().isAfter(from)) {
            throw new DomainException("SWAP_TOO_LATE", "Khung giờ của đơn đã kết thúc");
        }
        TimeRange remaining = new TimeRange(from, period.endAt());
        requireFree(booking, target, period);
        if (seated && bookings.existsSeated(target.getId(), booking.getId())) {
            throw new ConflictException("RESOURCE_STILL_OCCUPIED", "Vị trí " + target.getCode() + " vẫn còn khách trước chưa check-out");
        }
        resourceService.requireNoMaintenance(target, remaining);
        addons.recheck(booking, BranchAccess.branchOf(target), period);

        Money charged = request.centerFault() ? Money.ZERO : upgradeDifference(old, target, remaining);
        if (charged.isPositive()) {
            booking.getCharges().add(BookingCharge.of(booking, ChargeType.SWAP_DIFFERENCE, charged, remaining, now));
        }
        booking.setResource(target);
        if (seated) {
            old.setNeedsCleaning(true);
        }
        Booking saved = bookings.save(booking);
        audit.record(actor, "BOOKING_SWAPPED", "booking", bookingId, Map.of("resource", old.getCode()),
                Map.of("resource", target.getCode(), "charged", charged.amount(), "centerFault", request.centerFault()),
                request.reason());
        invoices.sync(saved);
        notifications.bookingSwapped(saved, old.getCode(), charged);
        return saved;
    }

    /**
     * BR-11, FR-PAY-07: đơn chờ hoàn tiền vì tiền về trễ; khách chọn một vị trí cùng loại còn trống thì đơn được xác nhận lại
     * và yêu cầu hoàn bị hủy.
     */
    public Booking relocate(Long bookingId, Long resourceId, Actor actor) {
        Booking booking = bookingService.get(bookingId, actor);
        BookingService.requireStatus(booking, Set.of(BookingStatus.REFUND_PENDING), "chọn chỗ khác");
        SpaceResource target = lock(resourceId);
        if (target.getType() != booking.getResource().getType()) {
            throw new DomainException("RELOCATE_NOT_ALLOWED", "Chỉ chọn được vị trí cùng loại");
        }
        Branch branch = BranchAccess.branchOf(target);
        LocalDateTime now = now();
        if (!booking.getPeriod().endAt().isAfter(now)) {
            throw new DomainException("START_IN_PAST", "Khung giờ của đơn đã qua");
        }
        resourceService.requireBookable(target, booking.getPartySize());
        requireFree(booking, target, booking.getPeriod());
        resourceService.requireNoMaintenance(target, booking.getPeriod());
        addons.recheck(booking, branch, booking.getPeriod());
        refunds.cancelLatePaymentRefund(booking);
        booking.setResource(target);
        BookingService.changeStatus(booking, BookingStatus.CONFIRMED, now);
        Booking saved = bookings.save(booking);
        invoices.sync(saved);
        notifications.bookingConfirmed(saved);
        return saved;
    }

    private void requireFree(Booking booking, SpaceResource target, TimeRange period) {
        if (bookings.existsOccupying(target.getId(), period, booking.getId())) {
            throw new ConflictException("SLOT_UNAVAILABLE", "Vị trí " + target.getCode() + " đã có người đặt trong khung giờ này");
        }
    }

    private Money upgradeDifference(SpaceResource old, SpaceResource target, TimeRange range) {
        long before = pricing.quote(old.getType(), range).total().amount();
        long after = pricing.quote(target.getType(), range).total().amount();
        return Money.vnd(Math.max(0, after - before));
    }

    private SpaceResource lock(Long id) {
        return resources.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("Vị trí", id));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
