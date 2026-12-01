package com.cowork.dataaccess.repository;

import com.cowork.dataaccess.entity.MembershipUsage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface MembershipUsageRepository extends JpaRepository<MembershipUsage, Long> {

    List<MembershipUsage> findByBookingId(Long bookingId);

    /** FR-RPT-04: phút gói đã dùng cho các đơn của chi nhánh bắt đầu trong [from, to). */
    @Query("""
            select u from MembershipUsage u join fetch u.pass p join fetch p.plan join u.booking b join b.resource r join r.zone z
            where z.branch.id = :branchId and u.status = com.cowork.dataaccess.enums.MembershipUsageStatus.USED
              and b.period.startAt >= :from and b.period.startAt < :to
            """)
    List<MembershipUsage> findUsedBetween(@Param("branchId") Long branchId, @Param("from") LocalDateTime from,
                                          @Param("to") LocalDateTime to);
}
