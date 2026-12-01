package com.cowork.business.service;

import com.cowork.business.exception.ConflictException;
import com.cowork.business.exception.DomainException;
import com.cowork.business.exception.NotFoundException;
import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.entity.BookingCharge;
import com.cowork.dataaccess.entity.Branch;
import com.cowork.dataaccess.entity.MenuItem;
import com.cowork.dataaccess.entity.ServiceOrder;
import com.cowork.dataaccess.entity.ServiceOrderItem;
import com.cowork.dataaccess.enums.BookingStatus;
import com.cowork.dataaccess.enums.ChargeType;
import com.cowork.dataaccess.enums.ServiceOrderStatus;
import com.cowork.dataaccess.enums.StaffRole;
import com.cowork.dataaccess.repository.BookingRepository;
import com.cowork.dataaccess.repository.CompensationRepository;
import com.cowork.dataaccess.repository.MenuItemRepository;
import com.cowork.dataaccess.repository.ServiceOrderRepository;
import com.cowork.dataaccess.repository.StaffRepository;
import com.cowork.dataaccess.valueobject.Money;
import com.cowork.dataaccess.valueobject.TimeRange;
import com.cowork.dto.Actor;
import com.cowork.dto.ServiceDtos.MenuEntry;
import com.cowork.dto.ServiceDtos.OrderLineRequest;
import com.cowork.dto.ServiceDtos.PlaceOrderRequest;
import com.cowork.dto.ServiceDtos.ServiceOrderResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * UC10, UC16: gọi đồ ăn uống tại chỗ. NEW → PREPARING → DELIVERED (hoặc REJECTED khi chưa giao).
 * <ul>
 *   <li>Tiền cộng vào đơn (khoản SERVICE) lúc giao món; món bị từ chối không tính tiền.</li>
 *   <li>BR-10: mỗi đơn miễn phí một cốc nước, cộng thêm số cốc được đền bù (UC18). Khóa dòng đơn trước khi đếm
 *       nên hai lần gọi cùng lúc không cùng lấy một cốc.</li>
 * </ul>
 */
@Service
@Transactional
public class ServiceOrderService {

    private static final int FREE_DRINKS_PER_BOOKING = 1;
    private static final Set<BookingStatus> IN_USE = EnumSet.of(BookingStatus.CHECKED_IN, BookingStatus.OVERSTAY);
    private static final Set<ServiceOrderStatus> OPEN = EnumSet.of(ServiceOrderStatus.NEW, ServiceOrderStatus.PREPARING);

    private final ServiceOrderRepository orders;
    private final MenuItemRepository menuItems;
    private final BookingRepository bookings;
    private final CompensationRepository compensations;
    private final StaffRepository staff;
    private final NotificationService notifications;
    private final Clock clock;

    public ServiceOrderService(ServiceOrderRepository orders, MenuItemRepository menuItems, BookingRepository bookings,
                               CompensationRepository compensations, StaffRepository staff, NotificationService notifications,
                               Clock clock) {
        this.orders = orders;
        this.menuItems = menuItems;
        this.bookings = bookings;
        this.compensations = compensations;
        this.staff = staff;
        this.notifications = notifications;
        this.clock = clock;
    }

    /** Thực đơn đang bán của chi nhánh. */
    @Transactional(readOnly = true)
    public List<MenuEntry> menu(Long branchId) {
        return menuItems.findOnSale(branchId).stream().map(MenuEntry::from).toList();
    }

    /** FR-SVC-01: khách đang ngồi gọi món, hoặc lễ tân gọi hộ. */
    public ServiceOrderResponse place(Long bookingId, PlaceOrderRequest request, Actor actor) {
        Booking booking = lockFor(bookingId, actor);
        if (!IN_USE.contains(booking.getStatus())) {
            throw new DomainException("INVALID_BOOKING_STATE", "Chỉ gọi món được khi khách đang ngồi (đã check-in)");
        }
        Branch branch = BranchAccess.branchOf(booking.getResource());
        ServiceOrder order = new ServiceOrder(booking, request.note());
        order.setCreatedAt(now());
        long freeDrinks = freeDrinksLeft(bookingId);
        for (OrderLineRequest line : request.items()) {
            MenuItem item = menuItems.findById(line.menuItemId()).orElseThrow(() -> new NotFoundException("Món", line.menuItemId()));
            boolean sameBranch = branch != null && item.getBranch().getId().equals(branch.getId());
            if (!item.isAvailable() || !sameBranch) {
                throw new ConflictException("MENU_ITEM_UNAVAILABLE", "Món " + item.getName() + " hiện không phục vụ tại chi nhánh này");
            }
            int free = item.isDrink() ? (int) Math.min(freeDrinks, line.quantity()) : 0;
            freeDrinks -= free;
            if (free > 0) {
                order.getItems().add(new ServiceOrderItem(order, item, free, 0, true));
            }
            if (line.quantity() > free) {
                order.getItems().add(new ServiceOrderItem(order, item, line.quantity() - free, item.getPrice(), false));
            }
        }
        ServiceOrder saved = orders.save(order);
        if (!actor.isStaff() && branch != null) {
            notifications.alertStaff(branch.getId(), List.of(StaffRole.RECEPTIONIST), booking,
                    "Đơn gọi món mới tại " + booking.getResource().getCode() + " (" + booking.getCode() + ")");
        }
        return ServiceOrderResponse.from(saved);
    }

    /** Đơn gọi món của một đơn đặt chỗ, mới nhất trước. */
    @Transactional(readOnly = true)
    public List<ServiceOrderResponse> listOf(Long bookingId, Actor actor) {
        Booking booking = bookings.findById(bookingId).orElseThrow(() -> new NotFoundException("Đơn đặt chỗ", bookingId));
        requireOwner(booking, actor);
        return orders.findByBooking(bookingId).stream().map(ServiceOrderResponse::from).toList();
    }

    /** Màn hình quầy: món đang chờ và đang làm của chi nhánh, cũ nhất trước. */
    @Transactional(readOnly = true)
    public List<ServiceOrderResponse> listOpen(Long branchId, Actor actor) {
        BranchAccess.require(actor, branchId);
        return orders.findInBranch(branchId, OPEN).stream().map(ServiceOrderResponse::from).toList();
    }

    public ServiceOrderResponse prepare(Long orderId, Actor actor) {
        ServiceOrder order = lockOrder(orderId, Set.of(ServiceOrderStatus.NEW), actor);
        order.setStatus(ServiceOrderStatus.PREPARING);
        order.setHandledBy(staff.getReferenceById(actor.id()));
        return ServiceOrderResponse.from(order);
    }

    /** Giao món: cộng tiền vào đơn. */
    public ServiceOrderResponse deliver(Long orderId, Actor actor) {
        ServiceOrder order = lockOrder(orderId, OPEN, actor);
        order.setHandledBy(staff.getReferenceById(actor.id()));
        Booking booking = bookings.findByIdForUpdate(order.getBooking().getId()).orElseThrow();
        if (!IN_USE.contains(booking.getStatus())) {
            throw new DomainException("INVALID_BOOKING_STATE", "Khách đã rời đi, hãy từ chối đơn gọi món này");
        }
        deliver(order, booking, now());
        notifications.serviceOrderUpdated(booking, "Món bạn gọi ở " + booking.getResource().getCode() + " đã được giao.");
        return ServiceOrderResponse.from(order);
    }

    public ServiceOrderResponse reject(Long orderId, String reason, Actor actor) {
        ServiceOrder order = lockOrder(orderId, OPEN, actor);
        order.setStatus(ServiceOrderStatus.REJECTED);
        order.setRejectReason(reason);
        order.setHandledBy(staff.getReferenceById(actor.id()));
        notifications.serviceOrderUpdated(order.getBooking(), "Quầy không phục vụ được món bạn gọi: " + reason);
        return ServiceOrderResponse.from(order);
    }

    /** Khách check-out: món đang làm được tính tiền như đã giao, món chưa nhận thì hủy. Gọi trong transaction check-out. */
    void closeForCheckOut(Booking booking, LocalDateTime now) {
        for (ServiceOrder order : orders.findByBooking(booking.getId())) {
            if (order.getStatus() == ServiceOrderStatus.PREPARING) {
                deliver(order, booking, now);
            } else if (order.getStatus() == ServiceOrderStatus.NEW) {
                order.setStatus(ServiceOrderStatus.REJECTED);
                order.setRejectReason("Khách đã check-out");
            }
        }
    }

    private static void deliver(ServiceOrder order, Booking booking, LocalDateTime now) {
        order.setStatus(ServiceOrderStatus.DELIVERED);
        long total = order.getItems().stream().mapToLong(i -> i.getUnitPrice() * i.getQuantity()).sum();
        if (total > 0) {
            // Khoản dịch vụ gắn với một thời điểm; cột start_at / end_at bắt buộc là khoảng nên ghi 1 phút.
            TimeRange moment = new TimeRange(now, now.plusMinutes(1));
            booking.getCharges().add(BookingCharge.of(booking, ChargeType.SERVICE, Money.vnd(total), moment, now));
        }
    }

    private long freeDrinksLeft(Long bookingId) {
        long used = orders.findByBooking(bookingId).stream()
                .filter(o -> o.getStatus() != ServiceOrderStatus.REJECTED)
                .flatMap(o -> o.getItems().stream())
                .filter(ServiceOrderItem::isFreeDrink)
                .mapToLong(ServiceOrderItem::getQuantity)
                .sum();
        return Math.max(0, FREE_DRINKS_PER_BOOKING + compensations.sumFreeDrinks(bookingId) - used);
    }

    private Booking lockFor(Long bookingId, Actor actor) {
        Booking booking = bookings.findByIdForUpdate(bookingId).orElseThrow(() -> new NotFoundException("Đơn đặt chỗ", bookingId));
        requireOwner(booking, actor);
        return booking;
    }

    /** Khách chỉ thao tác đơn của mình (đơn của người khác trả 404 như không tồn tại), nhân viên chỉ chi nhánh của mình. */
    private static void requireOwner(Booking booking, Actor actor) {
        if (actor.isStaff()) {
            BranchAccess.require(actor, booking.getResource());
            return;
        }
        boolean owner = actor.isCustomer() && booking.getCustomer().getId().equals(actor.id());
        if (!owner && !booking.getId().equals(actor.bookingId())) {
            throw new NotFoundException("Đơn đặt chỗ", booking.getId());
        }
    }

    private ServiceOrder lockOrder(Long orderId, Set<ServiceOrderStatus> allowed, Actor actor) {
        ServiceOrder order = orders.findByIdForUpdate(orderId).orElseThrow(() -> new NotFoundException("Đơn gọi món", orderId));
        BranchAccess.require(actor, order.getBooking().getResource());
        if (!allowed.contains(order.getStatus())) {
            throw new DomainException("INVALID_ORDER_STATE", "Đơn gọi món đang ở trạng thái " + order.getStatus());
        }
        return order;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
