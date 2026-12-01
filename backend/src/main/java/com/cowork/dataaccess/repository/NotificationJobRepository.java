package com.cowork.dataaccess.repository;

import com.cowork.dataaccess.entity.NotificationJob;
import com.cowork.dataaccess.enums.NotificationJobStatus;
import com.cowork.dataaccess.enums.NotificationType;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface NotificationJobRepository extends JpaRepository<NotificationJob, Long> {

    /** Giá trị Hibernate hiểu là SKIP LOCKED (LockOptions.SKIP_LOCKED). */
    String SKIP_LOCKED = "-2";

    /** Chống gửi trùng: đơn đã có thông báo loại {@code type} cho đúng mốc {@code sendAt} chưa. */
    boolean existsByBookingIdAndTypeAndSendAt(Long bookingId, NotificationType type, LocalDateTime sendAt);

    List<NotificationJob> findByBookingIdOrderByIdAsc(Long bookingId);

    /** Tin tới hạn gửi (lần đầu hoặc thử lại), cũ nhất trước. Dòng dữ liệu cũ không có nội dung thì bỏ qua. */
    @Query("""
            select j.id from NotificationJob j
            where j.status = :status and j.message is not null
              and coalesce(j.nextAttemptAt, j.sendAt) <= :now
            order by j.id
            """)
    List<Long> findDueIds(@Param("status") NotificationJobStatus status, @Param("now") LocalDateTime now, Pageable page);

    /**
     * Khóa một tin để gửi. Dòng đang bị server khác khóa thì bỏ qua (SKIP LOCKED) thay vì chờ,
     * nên hai server quét cùng lúc không gửi trùng và không chặn nhau.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = SKIP_LOCKED))
    @Query("select j from NotificationJob j where j.id = :id")
    Optional<NotificationJob> lockSkippingLocked(@Param("id") Long id);

    /** FR-NOTI-05: hủy các tin hẹn giờ loại {@code type} chưa gửi của đơn. Chạy ngay (không đợi flush) để tạo lại được cùng mốc. */
    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("""
            update NotificationJob j set j.status = com.cowork.dataaccess.enums.NotificationJobStatus.CANCELLED
            where j.booking.id = :bookingId and j.type = :type
              and j.status = com.cowork.dataaccess.enums.NotificationJobStatus.SCHEDULED
            """)
    int cancelScheduled(@Param("bookingId") Long bookingId, @Param("type") NotificationType type);
}
