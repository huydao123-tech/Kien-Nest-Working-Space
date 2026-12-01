package com.cowork.dataaccess.repository;

import com.cowork.dataaccess.entity.Refund;
import com.cowork.dataaccess.enums.RefundStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface RefundRepository extends JpaRepository<Refund, Long> {

    List<Refund> findByPaymentBookingIdOrderByIdAsc(Long bookingId);

    /** Danh sách yêu cầu hoàn theo trạng thái, nạp kèm giao dịch và đơn để hiển thị mã đơn (tránh N+1). */
    @Query("""
            select r from Refund r
            join fetch r.payment p
            join fetch p.booking b
            where r.status = :status
            order by r.id asc
            """)
    List<Refund> findWithBookingByStatus(@Param("status") RefundStatus status);

    /** Tổng đã hoặc sẽ hoàn của một giao dịch (không tính yêu cầu đã hủy) — để không hoàn quá số khách đã trả. */
    @Query("""
            select coalesce(sum(r.amount), 0) from Refund r
            where r.payment.id = :paymentId and r.status <> com.cowork.dataaccess.enums.RefundStatus.CANCELLED
            """)
    long sumActiveByPayment(@Param("paymentId") Long paymentId);

    /**
     * FR-PAY-08: yêu cầu qua cổng cần xử lý: đang chờ (REQUESTED), hoặc kẹt ở PROCESSING từ trước {@code stuckBefore}
     * (server chết giữa chừng). Tiền thu tại quầy không hoàn qua cổng được nên bỏ qua.
     */
    @Query("""
            select r.id from Refund r join r.payment p
            where p.gatewayTransactionId is not null
              and (r.status = com.cowork.dataaccess.enums.RefundStatus.REQUESTED
                   or (r.status = com.cowork.dataaccess.enums.RefundStatus.PROCESSING and r.processingAt < :stuckBefore))
            order by r.id
            """)
    List<Long> findProcessableIds(@Param("stuckBefore") LocalDateTime stuckBefore);

    /** FR-RPT-02: tiền đã hoàn của chi nhánh trong [from, to). */
    @Query("""
            select coalesce(sum(r.amount), 0) from Refund r join r.payment p join p.booking b join b.resource s join s.zone z
            where z.branch.id = :branchId and r.status = com.cowork.dataaccess.enums.RefundStatus.REFUNDED
              and r.completedAt >= :from and r.completedAt < :to
            """)
    long sumRefundedBetween(@Param("branchId") Long branchId, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** Đọc và khóa ghi yêu cầu hoàn (SELECT ... FOR UPDATE): hai người cùng bấm "đã hoàn" thì chỉ một người thành công. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Refund r where r.id = :id")
    Optional<Refund> findByIdForUpdate(@Param("id") Long id);
}
