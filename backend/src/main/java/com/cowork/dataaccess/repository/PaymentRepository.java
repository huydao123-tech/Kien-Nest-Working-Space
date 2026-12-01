package com.cowork.dataaccess.repository;

import com.cowork.dataaccess.entity.Payment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByGatewayTransactionId(String gatewayTransactionId);

    List<Payment> findByBookingId(Long bookingId);

    List<Payment> findByMembershipPassId(Long membershipPassId);

    /** FR-PAY-06: giao dịch qua cổng chưa rõ kết quả, tạo trước {@code createdBefore}. */
    @Query("""
            select p.id from Payment p
            where p.status in (com.cowork.dataaccess.enums.PaymentStatus.INITIATED,
                               com.cowork.dataaccess.enums.PaymentStatus.PENDING,
                               com.cowork.dataaccess.enums.PaymentStatus.UNCONFIRMED)
              and p.createdAt < :createdBefore
            order by p.id
            """)
    List<Long> findUnsettledIds(@Param("createdBefore") LocalDateTime createdBefore);

    /** FR-RPT-02: tiền thu được cho các đơn của chi nhánh trong [from, to). */
    @Query("""
            select coalesce(sum(p.amount), 0) from Payment p join p.booking b join b.resource r join r.zone z
            where z.branch.id = :branchId and p.status = com.cowork.dataaccess.enums.PaymentStatus.SUCCEEDED
              and p.completedAt >= :from and p.completedAt < :to
            """)
    long sumCollectedBetween(@Param("branchId") Long branchId, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** Giao dịch mua gói thành viên đã thành công trong [from, to) — gói dùng được ở mọi chi nhánh nên không lọc chi nhánh. */
    @Query("""
            select p from Payment p join fetch p.membershipPass mp join fetch mp.plan
            where p.status = com.cowork.dataaccess.enums.PaymentStatus.SUCCEEDED and p.completedAt >= :from and p.completedAt < :to
            """)
    List<Payment> findPassSalesBetween(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** Khóa ghi giao dịch trong lúc áp dụng kết quả đối soát. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :id")
    Optional<Payment> findByIdForUpdate(@Param("id") Long id);
}
