package com.cowork.business.service;

import com.cowork.config.NotificationProperties;
import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.entity.Customer;
import com.cowork.dataaccess.entity.MembershipPass;
import com.cowork.dataaccess.entity.NotificationJob;
import com.cowork.dataaccess.entity.SpaceResource;
import com.cowork.dataaccess.entity.Staff;
import com.cowork.dataaccess.enums.NotificationChannel;
import com.cowork.dataaccess.enums.NotificationType;
import com.cowork.dataaccess.enums.StaffRole;
import com.cowork.dataaccess.enums.StaffStatus;
import com.cowork.dataaccess.integration.NotificationSender.Recipient;
import com.cowork.dataaccess.integration.NotificationSender;
import com.cowork.dataaccess.repository.NotificationJobRepository;
import com.cowork.dataaccess.repository.StaffRepository;
import com.cowork.dataaccess.valueobject.Money;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.List;

/**
 * UC26: thông báo cho khách khi đơn đổi trạng thái, nhắc lịch (FR-NOTI-02), cảnh báo sắp hết giờ (FR-NOTI-03),
 * cảnh báo nội bộ cho nhân viên (FR-SYS-02). Các service khác gọi trực tiếp sau khi lưu.
 *
 * <p>Transactional outbox (notification.md Prompt 2): các hàm ở đây <b>không gửi</b>, chỉ ghi dòng {@code notification_job}
 * SCHEDULED trong cùng transaction với nghiệp vụ. Nghiệp vụ rollback thì tin cũng không còn; nghiệp vụ commit thì tin chắc
 * chắn còn để {@link NotificationDispatchService} gửi và thử lại. Riêng OTP gửi thẳng vì mã chỉ sống vài phút và
 * khách đang chờ ngay trên màn hình.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy");

    private final NotificationSender sender;
    private final NotificationJobRepository jobs;
    private final StaffRepository staff;
    private final Clock clock;
    private final NotificationProperties properties;

    public NotificationService(NotificationSender sender, NotificationJobRepository jobs, StaffRepository staff, Clock clock,
                               NotificationProperties properties) {
        this.sender = sender;
        this.jobs = jobs;
        this.staff = staff;
        this.clock = clock;
        this.properties = properties;
    }

    /** FR-NOTI-01: gửi mã đơn ngay khi xác nhận, và hẹn nhắc lịch trước giờ bắt đầu (FR-NOTI-02). */
    public void bookingConfirmed(Booking booking) {
        send(booking, NotificationType.BOOKING_CONFIRMED, "Đặt chỗ thành công. Mã đơn " + booking.getCode()
                + ", từ " + TIME.format(booking.getPeriod().startAt()) + " đến " + TIME.format(booking.getPeriod().endAt())
                + ". Xuất trình mã QR khi check-in.");
        scheduleReminder(booking);
    }

    public void holdExpired(Booking booking) {
        send(booking, NotificationType.BOOKING_RELEASED, "Đơn đặt chỗ của bạn đã hết thời gian giữ chỗ. Vị trí đã được giải phóng.");
    }

    public void paymentFailed(Booking booking) {
        send(booking, NotificationType.BOOKING_RELEASED, "Đơn đặt chỗ của bạn thanh toán không thành công. Vị trí đã được giải phóng.");
    }

    public void bookingCancelled(Booking booking, Money refund) {
        cancelReminder(booking);
        send(booking, NotificationType.BOOKING_CANCELLED, "Đơn đặt chỗ đã được hủy. Số tiền hoàn: " + refund.amount() + " VND.");
    }

    /** Đổi khung giờ thành công; {@code refund} > 0 khi khung mới rẻ hơn số tiền đã trả. */
    public void bookingRescheduled(Booking booking, Money refund) {
        String message = "Đơn " + booking.getCode() + " đã đổi sang " + TIME.format(booking.getPeriod().startAt())
                + " – " + TIME.format(booking.getPeriod().endAt()) + ".";
        if (refund.isPositive()) {
            message += " Số tiền chênh lệch được hoàn: " + refund.amount() + " VND.";
        }
        cancelReminder(booking);
        send(booking, NotificationType.BOOKING_CHANGED, message);
        scheduleReminder(booking);
    }

    /** Yêu cầu đổi chỗ không được thanh toán phần chênh (lỗi / quá hạn): đơn giữ nguyên chỗ cũ. */
    public void rescheduleCancelled(Booking booking) {
        send(booking, NotificationType.BOOKING_CHANGED, "Yêu cầu đổi chỗ của đơn " + booking.getCode() + " chưa được thanh toán nên đã hủy. Đơn giữ nguyên "
                + TIME.format(booking.getPeriod().startAt()) + " – " + TIME.format(booking.getPeriod().endAt()) + ".");
    }

    /** UC01: gửi mã OTP xác thực số điện thoại. */
    public void otp(String phone, String code) {
        sender.send(NotificationChannel.SMS, new Recipient(null, phone, null), "Ma xac thuc Cowork cua ban la " + code + ". Khong chia se ma nay cho bat ky ai.");
    }

    /** Khách đã trả tiền nhưng vị trí bị người khác đặt trước khi tiền về (BR-11). */
    public void refundAfterLatePayment(Booking booking, Money amount) {
        send(booking, NotificationType.REFUND, "Chúng tôi đã nhận thanh toán nhưng vị trí đã được đặt trước. "
                + amount.amount() + " VND sẽ được hoàn lại cho bạn.");
    }

    /** FR-PAY-07, BR-11: tiền về trễ và chỗ đã bị chiếm; khách được chọn chỗ tương đương tới {@code until}, không chọn thì hoàn tiền. */
    public void relocationOffered(Booking booking, Money amount, LocalDateTime until) {
        send(booking, NotificationType.REFUND, "Chúng tôi đã nhận " + amount.amount() + " VND của đơn " + booking.getCode()
                + " nhưng vị trí đã được đặt trước. Mở đơn để chọn chỗ tương đương trước " + TIME.format(until)
                + ", quá giờ này tiền sẽ được hoàn lại.");
    }

    /** FR-NOTI-04: nhân viên xác nhận đã hoàn tiền xong cho khách. */
    public void refundCompleted(Booking booking, Money amount) {
        send(booking, NotificationType.REFUND, "Đã hoàn " + amount.amount() + " VND cho đơn " + booking.getCode()
                + ". Tiền về tài khoản tùy thời gian xử lý của ngân hàng.");
    }

    /** UC24, BR-16: khách không check-in trong thời gian chờ, đơn chuyển NO_SHOW, không hoàn tiền. */
    public void noShow(Booking booking) {
        cancelReminder(booking);
        send(booking, NotificationType.BOOKING_RELEASED, "Đơn " + booking.getCode() + " (" + TIME.format(booking.getPeriod().startAt()) + " – "
                + TIME.format(booking.getPeriod().endAt()) + ") đã bị hủy do bạn không check-in đúng hạn. "
                + "Theo chính sách, đơn không được hoàn tiền.");
    }

    /** FR-OPS-07, FR-NOTI-04: vị trí của đơn chuyển sang bảo trì; quầy sẽ liên hệ sắp xếp lại. */
    public void resourceMaintenance(Booking booking) {
        send(booking, NotificationType.RESOURCE_MAINTENANCE, "Vị trí " + booking.getResource().getCode() + " của đơn " + booking.getCode() + " ("
                + TIME.format(booking.getPeriod().startAt()) + " – " + TIME.format(booking.getPeriod().endAt())
                + ") đang bảo trì. Nhân viên sẽ liên hệ để đổi sang chỗ tương đương hoặc hoàn tiền.");
    }

    /**
     * FR-NOTI-03, BR-05: cảnh báo sắp hết giờ, gửi khi còn {@code customer.notifyBeforeMinutes} phút (10 / 15 / 30,
     * mặc định 15) trước giờ kết thúc, kèm lời nhắc gia hạn nhanh. Mốc gửi là [giờ kết thúc − số phút, giờ kết thúc).
     * Mỗi mốc chỉ có một dòng {@code notification_job} (END_WARNING, sendAt) nên không nhắc trùng; gia hạn làm đổi
     * giờ kết thúc nên có mốc mới và được cảnh báo lại (FR-NOTI-05). Trả về {@code true} nếu đã ghi vào hàng đợi.
     */
    public boolean endWarning(Booking booking) {
        LocalDateTime now = now();
        Customer customer = booking.getCustomer();
        LocalDateTime endAt = booking.getPeriod().endAt();
        LocalDateTime sendAt = endAt.minusMinutes(customer.getNotifyBeforeMinutes());
        if (now.isBefore(sendAt) || !now.isBefore(endAt)) {
            return false;
        }
        if (jobs.existsByBookingIdAndTypeAndSendAt(booking.getId(), NotificationType.END_WARNING, sendAt)) {
            return false;
        }
        enqueue(booking, NotificationType.END_WARNING, sendAt, "Đơn " + booking.getCode() + " tại " + booking.getResource().getCode() + " sẽ hết giờ lúc "
                + TIME.format(endAt) + ". Mở ứng dụng, chọn \"Gia hạn\" để ngồi thêm nếu vị trí còn trống.");
        return true;
    }

    /**
     * FR-SYS-02: báo cho lễ tân đang hoạt động của chi nhánh chứa vị trí khi khách ngồi quá giờ.
     * Trả về số nhân viên đã nhận; chi nhánh không có lễ tân nào thì chỉ ghi log cảnh báo.
     */
    public int overstay(Booking booking) {
        SpaceResource resource = booking.getResource();
        List<Staff> receptionists = resource.getZone() == null ? List.of()
                : staff.findByBranchIdAndRoleAndStatusOrderByIdAsc(resource.getZone().getBranch().getId(),
                StaffRole.RECEPTIONIST, StaffStatus.ACTIVE);
        if (receptionists.isEmpty()) {
            log.warn("Đơn {} quá giờ nhưng chi nhánh của vị trí {} không có lễ tân nào để báo", booking.getCode(), resource.getCode());
            return 0;
        }
        String message = "Quá giờ: vị trí " + resource.getCode() + ", đơn " + booking.getCode() + " ("
                + booking.getCustomer().getContact().fullName() + ") đã hết giờ lúc " + TIME.format(booking.getPeriod().endAt())
                + " nhưng chưa check-out.";
        for (Staff member : receptionists) {
            alert(member, booking, message);
        }
        return receptionists.size();
    }

    /** UC15: quầy đổi chỗ cho khách; {@code charged} > 0 khi khách phải trả thêm chênh lệch. */
    public void bookingSwapped(Booking booking, String oldResourceCode, Money charged) {
        String message = "Đơn " + booking.getCode() + " đã chuyển từ " + oldResourceCode + " sang "
                + booking.getResource().getCode() + " (" + booking.getResource().getName() + ").";
        if (charged.isPositive()) {
            message += " Chênh lệch cần trả thêm: " + charged.amount() + " VND.";
        }
        send(booking, NotificationType.BOOKING_CHANGED, message);
    }

    /** UC10: quầy đổi trạng thái đơn gọi món. */
    public void serviceOrderUpdated(Booking booking, String message) {
        send(booking, NotificationType.SERVICE_ORDER, message);
    }

    /** UC18: khách được đền bù. */
    public void compensated(Booking booking, String message) {
        send(booking, NotificationType.COMPENSATION, message);
    }

    /** UC17, FR-SVC-03: ticket của khách đổi trạng thái. Khách vãng lai không gắn ticket thì không có ai để báo. */
    public void ticketUpdated(Customer reporter, Booking booking, String message) {
        if (reporter != null) {
            enqueue(reporter, booking, NotificationType.TICKET, now(), message);
        }
    }

    /** UC05: gói thành viên đã kích hoạt. */
    public void membershipActivated(MembershipPass pass) {
        enqueue(pass.getCustomer(), null, NotificationType.MEMBERSHIP, now(), "Gói \"" + pass.getPlan().getName()
                + "\" đã kích hoạt, dùng được tới " + TIME.format(pass.getExpiresAt()) + ".");
    }

    /** Cảnh báo nội bộ cho mọi nhân viên ACTIVE thuộc một trong các {@code roles} của chi nhánh (và quản trị toàn hệ thống). */
    public int alertStaff(Long branchId, Collection<StaffRole> roles, Booking booking, String message) {
        List<Staff> receivers = staff.findActiveByRoles(roles).stream()
                .filter(s -> s.getBranch() == null || s.getBranch().getId().equals(branchId))
                .toList();
        receivers.forEach(member -> alert(member, booking, message));
        return receivers.size();
    }

    private void alert(Staff member, Booking booking, String message) {
        NotificationJob job = new NotificationJob(null, booking, NotificationType.STAFF_ALERT, NotificationChannel.EMAIL, now());
        job.setStaff(member);
        job.setMessage(message);
        jobs.save(job);
    }

    /** FR-NOTI-02: hẹn nhắc lịch; đơn bắt đầu quá gần (đã qua mốc nhắc) thì không hẹn. */
    private void scheduleReminder(Booking booking) {
        LocalDateTime sendAt = booking.getPeriod().startAt().minus(properties.reminderBefore());
        if (sendAt.isAfter(now())) {
            enqueue(booking, NotificationType.CHECK_IN_REMINDER, sendAt, "Nhắc lịch: đơn " + booking.getCode() + " tại "
                    + booking.getResource().getCode() + " bắt đầu lúc " + TIME.format(booking.getPeriod().startAt())
                    + ". Nhớ mang theo mã QR.");
        }
    }

    /** FR-NOTI-05: đơn hủy / đổi giờ / không đến thì hủy lịch nhắc chưa gửi. */
    private void cancelReminder(Booking booking) {
        jobs.cancelScheduled(booking.getId(), NotificationType.CHECK_IN_REMINDER);
    }

    private void send(Booking booking, NotificationType type, String message) {
        enqueue(booking, type, now(), message);
    }

    private void enqueue(Booking booking, NotificationType type, LocalDateTime sendAt, String message) {
        enqueue(booking.getCustomer(), booking, type, sendAt, message);
    }

    /** Ghi một tin vào hàng đợi, kênh = kênh khách chọn (FR-NOTI-01). */
    private void enqueue(Customer customer, Booking booking, NotificationType type, LocalDateTime sendAt, String message) {
        NotificationJob job = new NotificationJob(customer, booking, type, customer.getPreferredChannel(), sendAt);
        job.setMessage(message);
        jobs.save(job);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
