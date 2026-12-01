package com.cowork.dto;

import com.cowork.dataaccess.entity.AuditLog;
import com.cowork.dataaccess.entity.Holiday;
import com.cowork.dataaccess.entity.MaintenanceWindow;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Quản trị: lịch bảo trì, ngày lễ, tham số hệ thống, nhật ký kiểm toán (quan-tri.md, van-hanh-quay.md). */
public final class AdminDtos {

    private AdminDtos() {
    }

    public record MaintenanceWindowRequest(@NotNull Long resourceId, @NotNull LocalDateTime startAt, @NotNull LocalDateTime endAt,
                                           @NotBlank @Size(max = 255) String reason) {
    }

    public record MaintenanceWindowResponse(Long id, Long resourceId, String resourceCode, LocalDateTime startAt,
                                            LocalDateTime endAt, String reason, String createdBy) {

        public static MaintenanceWindowResponse from(MaintenanceWindow w) {
            return new MaintenanceWindowResponse(w.getId(), w.getResource().getId(), w.getResource().getCode(), w.getStartAt(),
                    w.getEndAt(), w.getReason(), w.getCreatedBy() == null ? null : w.getCreatedBy().getFullName());
        }
    }

    public record HolidayRequest(@NotNull LocalDate date, @NotBlank @Size(max = 100) String name) {
    }

    public record HolidayResponse(Long id, LocalDate date, String name) {

        public static HolidayResponse from(Holiday h) {
            return new HolidayResponse(h.getId(), h.getDate(), h.getName());
        }
    }

    public record SettingRequest(@NotBlank @Size(max = 100) String value) {
    }

    /** {@code overridden} = đang dùng giá trị sửa trong database thay cho application.yml. */
    public record SettingResponse(String key, String label, String unit, String value, String min, String max, boolean overridden) {
    }

    public record AuditLogResponse(Long id, String actorName, String action, String entityType, Long entityId, String before,
                                   String after, String reason, LocalDateTime createdAt) {

        public static AuditLogResponse from(AuditLog a) {
            return new AuditLogResponse(a.getId(), a.getActor() == null ? null : a.getActor().getFullName(), a.getAction(),
                    a.getEntityType(), a.getEntityId(), a.getBeforeData(), a.getAfterData(), a.getReason(), a.getCreatedAt());
        }
    }
}
