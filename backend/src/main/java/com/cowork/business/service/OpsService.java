package com.cowork.business.service;

import com.cowork.config.BookingProperties;
import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.entity.SpaceResource;
import com.cowork.dataaccess.enums.BookingStatus;
import com.cowork.dataaccess.enums.ResourceStatus;
import com.cowork.dataaccess.enums.ServiceOrderStatus;
import com.cowork.dataaccess.enums.TicketStatus;
import com.cowork.dataaccess.repository.BookingRepository;
import com.cowork.dataaccess.repository.MaintenanceWindowRepository;
import com.cowork.dataaccess.repository.ServiceOrderRepository;
import com.cowork.dataaccess.repository.SpaceResourceRepository;
import com.cowork.dataaccess.repository.TicketRepository;
import com.cowork.dto.Actor;
import com.cowork.dto.OpsDtos.Dashboard;
import com.cowork.dto.OpsDtos.LiveBooking;
import com.cowork.dto.OpsDtos.LiveResource;
import com.cowork.dto.OpsDtos.LiveStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** FR-OPS-03: ảnh chụp tình trạng chi nhánh ngay lúc này. Trạng thái suy ra từ đơn và giờ hiện tại, không lưu riêng. */
@Service
@Transactional(readOnly = true)
public class OpsService {

    private static final Duration UPCOMING_WINDOW = Duration.ofHours(2);
    private static final Duration ENDING_SOON_WINDOW = Duration.ofMinutes(15);
    private static final Duration RESERVED_SOON_WINDOW = Duration.ofMinutes(30);
    private static final Set<ServiceOrderStatus> OPEN_ORDERS = EnumSet.of(ServiceOrderStatus.NEW, ServiceOrderStatus.PREPARING);
    private static final Set<TicketStatus> OPEN_TICKETS = EnumSet.of(TicketStatus.OPEN, TicketStatus.IN_PROGRESS, TicketStatus.ON_HOLD);

    private final SpaceResourceRepository resources;
    private final BookingRepository bookings;
    private final MaintenanceWindowRepository maintenanceWindows;
    private final ServiceOrderRepository orders;
    private final TicketRepository tickets;
    private final BookingProperties properties;
    private final Clock clock;

    public OpsService(SpaceResourceRepository resources, BookingRepository bookings, MaintenanceWindowRepository maintenanceWindows,
                      ServiceOrderRepository orders, TicketRepository tickets, BookingProperties properties, Clock clock) {
        this.resources = resources;
        this.bookings = bookings;
        this.maintenanceWindows = maintenanceWindows;
        this.orders = orders;
        this.tickets = tickets;
        this.properties = properties;
        this.clock = clock;
    }

    public Dashboard dashboard(Long branchId, Actor actor) {
        BranchAccess.require(actor, branchId);
        return snapshot(branchId);
    }

    /** Dùng nội bộ cho luồng đẩy realtime (quyền đã kiểm lúc mở kết nối). */
    Dashboard snapshot(Long branchId) {
        LocalDateTime now = LocalDateTime.now(clock);
        List<SpaceResource> all = resources.findInBranch(branchId);
        List<Booking> active = bookings.findLive(branchId, now.plus(UPCOMING_WINDOW));
        Map<Long, List<Booking>> byResource = active.stream().collect(Collectors.groupingBy(b -> b.getResource().getId()));
        List<Long> ids = all.stream().map(SpaceResource::getId).toList();
        Set<Long> underMaintenance = ids.isEmpty() ? Set.of()
                : new HashSet<>(maintenanceWindows.findResourceIds(ids, now, now.plusSeconds(1)));

        List<LiveResource> live = all.stream()
                .map(r -> liveOf(r, byResource.getOrDefault(r.getId(), List.of()), underMaintenance.contains(r.getId()), now))
                .toList();
        return new Dashboard(live,
                pick(active, b -> b.getStatus() == BookingStatus.CONFIRMED),
                pick(active, b -> b.getStatus() == BookingStatus.CHECKED_IN || b.getStatus() == BookingStatus.OVERSTAY),
                pick(active, b -> isEndingSoon(b, now)),
                pick(active, b -> isOverstay(b, now)),
                pick(active, b -> b.getStatus() == BookingStatus.CHECKED_OUT),
                orders.findInBranch(branchId, OPEN_ORDERS).size(),
                tickets.findInBranch(branchId, OPEN_TICKETS).size());
    }

    private LiveResource liveOf(SpaceResource r, List<Booking> all, boolean underMaintenance, LocalDateTime now) {
        Booking seated = all.stream()
                .filter(b -> b.getStatus() == BookingStatus.CHECKED_IN || b.getStatus() == BookingStatus.OVERSTAY)
                .findFirst().orElse(null);
        if (seated != null) {
            LiveStatus status = isOverstay(seated, now) ? LiveStatus.OVERSTAY
                    : isEndingSoon(seated, now) ? LiveStatus.ENDING_SOON : LiveStatus.OCCUPIED;
            return LiveResource.from(r, status, LiveBooking.from(seated));
        }
        if (r.getStatus() == ResourceStatus.MAINTENANCE || underMaintenance) {
            return LiveResource.from(r, LiveStatus.MAINTENANCE, null);
        }
        Booking next = all.stream()
                .filter(b -> b.getStatus() == BookingStatus.CONFIRMED || b.getStatus() == BookingStatus.HELD)
                .filter(b -> b.getPeriod().startAt().isBefore(now.plus(RESERVED_SOON_WINDOW)) && b.getPeriod().endAt().isAfter(now))
                .min(Comparator.comparing(b -> b.getPeriod().startAt())).orElse(null);
        if (r.isNeedsCleaning()) {
            return LiveResource.from(r, LiveStatus.CLEANING, next == null ? null : LiveBooking.from(next));
        }
        if (next == null) {
            return LiveResource.from(r, LiveStatus.FREE, null);
        }
        LiveStatus status = next.getStatus() == BookingStatus.HELD ? LiveStatus.HELD : LiveStatus.RESERVED;
        return LiveResource.from(r, status, LiveBooking.from(next));
    }

    private boolean isOverstay(Booking b, LocalDateTime now) {
        return b.getStatus() == BookingStatus.OVERSTAY
                || (b.getStatus() == BookingStatus.CHECKED_IN && now.isAfter(b.getPeriod().endAt().plus(properties.overstayGrace())));
    }

    private boolean isEndingSoon(Booking b, LocalDateTime now) {
        return b.getStatus() == BookingStatus.CHECKED_IN && !isOverstay(b, now)
                && !now.isBefore(b.getPeriod().endAt().minus(ENDING_SOON_WINDOW));
    }

    private static List<LiveBooking> pick(List<Booking> all, Predicate<Booking> condition) {
        return all.stream().filter(condition).sorted(Comparator.comparing(b -> b.getPeriod().startAt())).map(LiveBooking::from).toList();
    }
}
