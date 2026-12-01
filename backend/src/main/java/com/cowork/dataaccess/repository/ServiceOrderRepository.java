package com.cowork.dataaccess.repository;

import com.cowork.dataaccess.entity.ServiceOrder;
import com.cowork.dataaccess.enums.ServiceOrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ServiceOrderRepository extends JpaRepository<ServiceOrder, Long> {

    @Query("select o from ServiceOrder o join fetch o.booking b where b.id = :bookingId order by o.id desc")
    List<ServiceOrder> findByBooking(@Param("bookingId") Long bookingId);

    /** Đơn gọi món của một chi nhánh theo trạng thái, cũ nhất trước — màn hình quầy. */
    @Query("""
            select o from ServiceOrder o join fetch o.booking b join fetch b.resource r join fetch r.zone z
            where z.branch.id = :branchId and o.status in :statuses order by o.id
            """)
    List<ServiceOrder> findInBranch(@Param("branchId") Long branchId, @Param("statuses") Collection<ServiceOrderStatus> statuses);

    /** Khóa ghi để hai nhân viên không cùng giao / từ chối một đơn gọi món. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from ServiceOrder o where o.id = :id")
    Optional<ServiceOrder> findByIdForUpdate(@Param("id") Long id);
}
