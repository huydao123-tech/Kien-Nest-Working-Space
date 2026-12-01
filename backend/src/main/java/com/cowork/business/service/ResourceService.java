package com.cowork.business.service;

import com.cowork.business.exception.ConflictException;
import com.cowork.business.exception.DomainException;
import com.cowork.business.exception.NotFoundException;
import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.entity.Branch;
import com.cowork.dataaccess.entity.SpaceResource;
import com.cowork.dataaccess.enums.BookingStatus;
import com.cowork.dataaccess.enums.ResourceStatus;
import com.cowork.dataaccess.repository.BookingRepository;
import com.cowork.dataaccess.repository.MaintenanceWindowRepository;
import com.cowork.dataaccess.repository.SpaceResourceRepository;
import com.cowork.dataaccess.valueobject.TimeRange;
import com.cowork.dto.Actor;
import com.cowork.dto.BookingDtos.BookingSummary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Vị trí cho thuê và trạng thái khai thác. */
@Service
@Transactional
public class ResourceService {

    private final SpaceResourceRepository resources;
    private final BookingRepository bookings;
    private final NotificationService notifications;
    private final MaintenanceWindowRepository maintenanceWindows;
    private final AuditService audit;
    private final Clock clock;

    public ResourceService(SpaceResourceRepository resources, BookingRepository bookings, NotificationService notifications,
                           MaintenanceWindowRepository maintenanceWindows, AuditService audit, Clock clock) {
        this.resources = resources;
        this.bookings = bookings;
        this.notifications = notifications;
        this.maintenanceWindows = maintenanceWindows;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    /** Nhân viên thuộc chi nhánh chỉ thấy vị trí của chi nhánh mình (FR-AUTH-04). */
    public List<SpaceResource> list(Actor actor) {
        return resources.findAllByOrderByCodeAsc().stream()
                .filter(r -> actor.branchId() == null || isInBranch(r, actor.branchId()))
                .toList();
    }

    /** BR-09, BR-14: chỉ vị trí đang khai thác và đủ sức chứa mới nhận đặt. */
    public void requireBookable(SpaceResource resource, int partySize) {
        if (resource.getStatus() != ResourceStatus.ACTIVE) {
            throw new ConflictException("RESOURCE_NOT_BOOKABLE", "Vị trí " + resource.getCode() + " đang " + resource.getStatus());
        }
        if (partySize > resource.getCapacity()) {
            throw new DomainException("CAPACITY_EXCEEDED",
                    "Vị trí " + resource.getCode() + " chỉ chứa tối đa " + resource.getCapacity() + " người");
        }
    }

    /** FR-ADM-02: vị trí có lịch bảo trì giao với khung giờ thì không nhận đặt. Gọi sau khi đã khóa dòng vị trí. */
    public void requireNoMaintenance(SpaceResource resource, TimeRange period) {
        if (maintenanceWindows.existsOverlap(resource.getId(), period.startAt(), period.endAt())) {
            throw new ConflictException("RESOURCE_UNDER_MAINTENANCE",
                    "Vị trí " + resource.getCode() + " có lịch bảo trì trong khung giờ này");
        }
    }

    /**
     * UC17: chặn đặt mới trên vị trí gặp sự cố, rồi báo cho khách của các đơn đã thanh toán (CONFIRMED) chưa kết thúc
     * trên vị trí này (FR-OPS-07, FR-NOTI-04). Vị trí đã ở bảo trì thì giữ nguyên, không báo lại.
     * Khóa dòng vị trí trước: khách đang giữ chỗ cùng lúc thì hoặc đặt xong trước (có trong danh sách báo),
     * hoặc chờ rồi thấy vị trí đã bảo trì. Quầy sắp xếp lại bằng đổi chỗ (UC15), danh sách ở {@link #affectedBookings}.
     */
    public SpaceResource markMaintenance(Long id, Actor actor) {
        SpaceResource resource = lock(id);
        BranchAccess.require(actor, resource);
        if (resource.getStatus() == ResourceStatus.INACTIVE) {
            throw new DomainException("RESOURCE_INACTIVE", "Vị trí đã ngưng khai thác");
        }
        if (resource.getStatus() == ResourceStatus.MAINTENANCE) {
            return resource;
        }
        resource.setStatus(ResourceStatus.MAINTENANCE);
        SpaceResource saved = resources.save(resource);
        audit.record(actor, "RESOURCE_MAINTENANCE", "space_resource", id, Map.of("status", "ACTIVE"),
                Map.of("status", "MAINTENANCE"), null);
        confirmedFrom(id).forEach(notifications::resourceMaintenance);
        return saved;
    }

    public SpaceResource reactivate(Long id, Actor actor) {
        SpaceResource resource = lock(id);
        BranchAccess.require(actor, resource);
        resource.setStatus(ResourceStatus.ACTIVE);
        return resources.save(resource);
    }

    /** FR-CHK-08: quầy xác nhận đã dọn xong vị trí sau khi khách check-out. */
    public SpaceResource markCleaned(Long id, Actor actor) {
        SpaceResource resource = lock(id);
        BranchAccess.require(actor, resource);
        resource.setNeedsCleaning(false);
        return resources.save(resource);
    }

    /** FR-OPS-07: các đơn đã thanh toán, chưa kết thúc trên vị trí — quầy dùng để đổi chỗ / hoàn tiền khi vị trí bảo trì. */
    @Transactional(readOnly = true)
    public List<BookingSummary> affectedBookings(Long id, Actor actor) {
        SpaceResource resource = resources.findById(id).orElseThrow(() -> new NotFoundException("Vị trí", id));
        BranchAccess.require(actor, resource);
        return confirmedFrom(id).stream().map(BookingSummary::from).toList();
    }

    private static boolean isInBranch(SpaceResource resource, Long branchId) {
        Branch branch = BranchAccess.branchOf(resource);
        return branch != null && branch.getId().equals(branchId);
    }

    private List<Booking> confirmedFrom(Long resourceId) {
        return bookings.findByResourceIdAndStatusAndPeriodEndAtAfterOrderByPeriodStartAtAsc(
                resourceId, BookingStatus.CONFIRMED, LocalDateTime.now(clock));
    }

    private SpaceResource lock(Long id) {
        return resources.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("Vị trí", id));
    }
}
