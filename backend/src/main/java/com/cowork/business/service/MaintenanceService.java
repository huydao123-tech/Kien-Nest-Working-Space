package com.cowork.business.service;

import com.cowork.business.exception.DomainException;
import com.cowork.business.exception.NotFoundException;
import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.entity.MaintenanceWindow;
import com.cowork.dataaccess.entity.SpaceResource;
import com.cowork.dataaccess.enums.BookingStatus;
import com.cowork.dataaccess.repository.BookingRepository;
import com.cowork.dataaccess.repository.MaintenanceWindowRepository;
import com.cowork.dataaccess.repository.SpaceResourceRepository;
import com.cowork.dataaccess.repository.StaffRepository;
import com.cowork.dto.Actor;
import com.cowork.dto.AdminDtos.MaintenanceWindowRequest;
import com.cowork.dto.AdminDtos.MaintenanceWindowResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** FR-ADM-02: lịch bảo trì vị trí theo khoảng thời gian. Trong khoảng này không nhận đặt; đơn đã thanh toán thì báo khách. */
@Service
@Transactional
public class MaintenanceService {

    private final MaintenanceWindowRepository windows;
    private final SpaceResourceRepository resources;
    private final BookingRepository bookings;
    private final StaffRepository staff;
    private final NotificationService notifications;
    private final AuditService audit;
    private final Clock clock;

    public MaintenanceService(MaintenanceWindowRepository windows, SpaceResourceRepository resources, BookingRepository bookings,
                              StaffRepository staff, NotificationService notifications, AuditService audit, Clock clock) {
        this.windows = windows;
        this.resources = resources;
        this.bookings = bookings;
        this.staff = staff;
        this.notifications = notifications;
        this.audit = audit;
        this.clock = clock;
    }

    /** Lịch bảo trì chưa kết thúc. */
    @Transactional(readOnly = true)
    public List<MaintenanceWindowResponse> listUpcoming(Actor actor) {
        return windows.findEndingAfter(now()).stream()
                .filter(w -> actor.branchId() == null || isInBranch(w.getResource(), actor.branchId()))
                .map(MaintenanceWindowResponse::from).toList();
    }

    /** Khóa vị trí trước khi ghi lịch, để đơn đang giữ chỗ cùng lúc không lọt vào khoảng bảo trì. */
    public MaintenanceWindowResponse create(MaintenanceWindowRequest request, Actor actor) {
        if (!request.endAt().isAfter(request.startAt()) || !request.endAt().isAfter(now())) {
            throw new DomainException("INVALID_TIME_RANGE", "Khoảng bảo trì phải có giờ kết thúc sau giờ bắt đầu và chưa qua");
        }
        SpaceResource resource = resources.findByIdForUpdate(request.resourceId())
                .orElseThrow(() -> new NotFoundException("Vị trí", request.resourceId()));
        BranchAccess.require(actor, resource);
        MaintenanceWindow window = new MaintenanceWindow();
        window.setResource(resource);
        window.setStartAt(request.startAt());
        window.setEndAt(request.endAt());
        window.setReason(request.reason().trim());
        window.setCreatedBy(staff.findById(actor.id()).orElseThrow(() -> new NotFoundException("Nhân viên", actor.id())));
        window.setCreatedAt(now());
        MaintenanceWindow saved = windows.save(window);
        audit.record(actor, "MAINTENANCE_SCHEDULED", "space_resource", resource.getId(), null,
                Map.of("startAt", request.startAt().toString(), "endAt", request.endAt().toString()), saved.getReason());
        affected(resource.getId(), request.startAt(), request.endAt()).forEach(notifications::resourceMaintenance);
        return MaintenanceWindowResponse.from(saved);
    }

    public void delete(Long id, Actor actor) {
        MaintenanceWindow window = windows.findById(id).orElseThrow(() -> new NotFoundException("Lịch bảo trì", id));
        BranchAccess.require(actor, window.getResource());
        windows.delete(window);
    }

    private List<Booking> affected(Long resourceId, LocalDateTime startAt, LocalDateTime endAt) {
        return bookings.findByResourceIdAndStatusAndPeriodEndAtAfterOrderByPeriodStartAtAsc(resourceId, BookingStatus.CONFIRMED, startAt)
                .stream().filter(b -> b.getPeriod().startAt().isBefore(endAt)).toList();
    }

    private static boolean isInBranch(SpaceResource resource, Long branchId) {
        return BranchAccess.branchOf(resource) != null && BranchAccess.branchOf(resource).getId().equals(branchId);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
