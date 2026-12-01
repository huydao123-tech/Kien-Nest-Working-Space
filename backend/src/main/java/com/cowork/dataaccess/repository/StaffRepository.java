package com.cowork.dataaccess.repository;

import com.cowork.dataaccess.entity.Staff;
import com.cowork.dataaccess.enums.StaffRole;
import com.cowork.dataaccess.enums.StaffStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StaffRepository extends JpaRepository<Staff, Long> {

    Optional<Staff> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    List<Staff> findAllByOrderByIdAsc();

    /** Nhân viên đang hoạt động thuộc một trong các vai trò — nhận cảnh báo nội bộ. */
    @Query("""
            select s from Staff s left join fetch s.branch
            where s.role in :roles and s.status = com.cowork.dataaccess.enums.StaffStatus.ACTIVE order by s.id
            """)
    List<Staff> findActiveByRoles(@Param("roles") Collection<StaffRole> roles);

    /** FR-SYS-02: nhân viên một vai trò, đang hoạt động, của một chi nhánh (ví dụ lễ tân nhận cảnh báo quá giờ). */
    List<Staff> findByBranchIdAndRoleAndStatusOrderByIdAsc(Long branchId, StaffRole role, StaffStatus status);
}
