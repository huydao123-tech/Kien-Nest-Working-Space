package com.cowork.dataaccess.repository;

import com.cowork.dataaccess.entity.Compensation;
import com.cowork.dataaccess.enums.CompensationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CompensationRepository extends JpaRepository<Compensation, Long> {

    @Query("""
            select c from Compensation c join fetch c.booking b join fetch b.resource r join fetch r.zone z
            join fetch c.createdBy left join fetch c.approvedBy left join fetch c.voucher
            where z.branch.id = :branchId and c.status in :statuses order by c.id desc
            """)
    List<Compensation> findInBranch(@Param("branchId") Long branchId, @Param("statuses") Collection<CompensationStatus> statuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Compensation c where c.id = :id")
    Optional<Compensation> findByIdForUpdate(@Param("id") Long id);

    /** Số cốc nước miễn phí đền bù đã duyệt cho đơn. */
    @Query("""
            select coalesce(sum(c.value), 0) from Compensation c
            where c.booking.id = :bookingId
              and c.type = com.cowork.dataaccess.enums.CompensationType.FREE_DRINK
              and c.status = com.cowork.dataaccess.enums.CompensationStatus.APPROVED
            """)
    long sumFreeDrinks(@Param("bookingId") Long bookingId);

    @Query("""
            select c from Compensation c join fetch c.booking b join b.resource r join r.zone z
            where z.branch.id = :branchId and c.status = com.cowork.dataaccess.enums.CompensationStatus.APPROVED
              and c.createdAt >= :from and c.createdAt < :to
            """)
    List<Compensation> findApprovedBetween(@Param("branchId") Long branchId, @Param("from") LocalDateTime from,
                                           @Param("to") LocalDateTime to);
}
