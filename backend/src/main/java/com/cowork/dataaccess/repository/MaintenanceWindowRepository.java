package com.cowork.dataaccess.repository;

import com.cowork.dataaccess.entity.MaintenanceWindow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface MaintenanceWindowRepository extends JpaRepository<MaintenanceWindow, Long> {

    @Query("""
            select count(w) > 0 from MaintenanceWindow w
            where w.resource.id = :resourceId and w.startAt < :endAt and w.endAt > :startAt
            """)
    boolean existsOverlap(@Param("resourceId") Long resourceId, @Param("startAt") LocalDateTime startAt,
                          @Param("endAt") LocalDateTime endAt);

    /** Trong các vị trí {@code resourceIds}, id các vị trí có lịch bảo trì giao với [startAt, endAt). */
    @Query("""
            select distinct w.resource.id from MaintenanceWindow w
            where w.resource.id in :resourceIds and w.startAt < :endAt and w.endAt > :startAt
            """)
    List<Long> findResourceIds(@Param("resourceIds") Collection<Long> resourceIds, @Param("startAt") LocalDateTime startAt,
                               @Param("endAt") LocalDateTime endAt);

    @Query("""
            select w from MaintenanceWindow w join fetch w.resource r left join fetch w.createdBy
            where w.endAt > :after order by w.startAt, w.id
            """)
    List<MaintenanceWindow> findEndingAfter(@Param("after") LocalDateTime after);
}
