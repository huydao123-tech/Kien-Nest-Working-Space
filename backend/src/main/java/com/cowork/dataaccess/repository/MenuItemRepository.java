package com.cowork.dataaccess.repository;

import com.cowork.dataaccess.entity.MenuItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface MenuItemRepository extends JpaRepository<MenuItem, Long> {

    /** Món đang bán của chi nhánh, xếp theo nhóm. */
    @Query("""
            select m from MenuItem m join fetch m.category c
            where m.branch.id = :branchId and m.isAvailable = true
            order by c.sortOrder, c.id, m.name
            """)
    List<MenuItem> findOnSale(@Param("branchId") Long branchId);


    List<MenuItem> findAllByOrderByIdAsc();
}
