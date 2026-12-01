package com.cowork.dataaccess.repository;

import com.cowork.dataaccess.entity.VoucherRedemption;
import com.cowork.dataaccess.enums.VoucherRedemptionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface VoucherRedemptionRepository extends JpaRepository<VoucherRedemption, Long> {

    /** FR-RPT-04: lượt voucher đã dùng cho các đơn của chi nhánh bắt đầu trong [from, to). */
    @Query("""
            select vr from VoucherRedemption vr join fetch vr.voucher join vr.booking b join b.resource r join r.zone z
            where z.branch.id = :branchId and vr.status = com.cowork.dataaccess.enums.VoucherRedemptionStatus.USED
              and b.period.startAt >= :from and b.period.startAt < :to
            """)
    List<VoucherRedemption> findUsedBetween(@Param("branchId") Long branchId, @Param("from") LocalDateTime from,
                                            @Param("to") LocalDateTime to);

    Optional<VoucherRedemption> findByBookingId(Long bookingId);

    /** Số lượt một khách đang giữ hoặc đã dùng một voucher — cho giới hạn lượt / khách (BR-12). */
    long countByVoucherIdAndCustomerIdAndStatusIn(Long voucherId, Long customerId, Collection<VoucherRedemptionStatus> statuses);
}
