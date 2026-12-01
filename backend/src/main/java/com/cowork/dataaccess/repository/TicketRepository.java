package com.cowork.dataaccess.repository;

import com.cowork.dataaccess.entity.Ticket;
import com.cowork.dataaccess.enums.TicketStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TicketRepository extends JpaRepository<Ticket, Long> {

    @Query("""
            select t from Ticket t join fetch t.resource r join fetch r.zone z
            left join fetch t.assignee left join fetch t.reportedBy
            where z.branch.id = :branchId and t.status in :statuses order by t.id
            """)
    List<Ticket> findInBranch(@Param("branchId") Long branchId, @Param("statuses") Collection<TicketStatus> statuses);

    @Query("select t from Ticket t join fetch t.resource left join fetch t.assignee where t.reportedBy.id = :customerId order by t.id desc")
    List<Ticket> findByReporter(@Param("customerId") Long customerId);

    @Query("select t from Ticket t join fetch t.resource left join fetch t.assignee where t.booking.id = :bookingId order by t.id desc")
    List<Ticket> findByBooking(@Param("bookingId") Long bookingId);

    @Query("""
            select t from Ticket t join fetch t.resource r join r.zone z
            where z.branch.id = :branchId and t.createdAt >= :from and t.createdAt < :to
            """)
    List<Ticket> findCreatedBetween(@Param("branchId") Long branchId, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Ticket t where t.id = :id")
    Optional<Ticket> findByIdForUpdate(@Param("id") Long id);
}
