package com.cowork.presentation.controller;

import com.cowork.business.service.AuditService;
import com.cowork.business.service.HolidayService;
import com.cowork.business.service.MaintenanceService;
import com.cowork.business.service.SettingService;
import com.cowork.dto.AdminDtos.AuditLogResponse;
import com.cowork.dto.AdminDtos.HolidayRequest;
import com.cowork.dto.AdminDtos.HolidayResponse;
import com.cowork.dto.AdminDtos.MaintenanceWindowRequest;
import com.cowork.dto.AdminDtos.MaintenanceWindowResponse;
import com.cowork.dto.AdminDtos.SettingRequest;
import com.cowork.dto.AdminDtos.SettingResponse;
import com.cowork.dto.BookingDtos.PageResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.function.Function;

/** FR-ADM-02..04, FR-OPS-09: lịch bảo trì, ngày lễ, tham số, nhật ký kiểm toán. */
@RestController
@RequestMapping("/api/admin")
class SystemController {

    private final MaintenanceService maintenance;
    private final HolidayService holidays;
    private final SettingService settings;
    private final AuditService audit;

    SystemController(MaintenanceService maintenance, HolidayService holidays, SettingService settings, AuditService audit) {
        this.maintenance = maintenance;
        this.holidays = holidays;
        this.settings = settings;
        this.audit = audit;
    }

    @GetMapping("/maintenance-windows")
    @PreAuthorize(Roles.ALL_STAFF)
    List<MaintenanceWindowResponse> listMaintenance(@AuthenticationPrincipal Jwt jwt) {
        return maintenance.listUpcoming(Roles.actorOf(jwt));
    }

    @PostMapping("/maintenance-windows")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.MAINTENANCE)
    MaintenanceWindowResponse createMaintenance(@Valid @RequestBody MaintenanceWindowRequest request, @AuthenticationPrincipal Jwt jwt) {
        return maintenance.create(request, Roles.actorOf(jwt));
    }

    @DeleteMapping("/maintenance-windows/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(Roles.MAINTENANCE)
    void deleteMaintenance(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        maintenance.delete(id, Roles.actorOf(jwt));
    }

    @GetMapping("/holidays")
    @PreAuthorize(Roles.ALL_STAFF)
    List<HolidayResponse> listHolidays() {
        return holidays.list();
    }

    @PostMapping("/holidays")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.ADMIN_MANAGER)
    HolidayResponse createHoliday(@Valid @RequestBody HolidayRequest request) {
        return holidays.create(request);
    }

    @DeleteMapping("/holidays/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(Roles.ADMIN_MANAGER)
    void deleteHoliday(@PathVariable Long id) {
        holidays.delete(id);
    }

    @GetMapping("/settings")
    @PreAuthorize(Roles.ADMIN_MANAGER)
    List<SettingResponse> listSettings() {
        return settings.list();
    }

    /** Tham số áp dụng cho mọi chi nhánh nên chỉ ADMIN sửa. */
    @PutMapping("/settings/{key}")
    @PreAuthorize(Roles.ADMIN)
    SettingResponse updateSetting(@PathVariable String key, @Valid @RequestBody SettingRequest request, @AuthenticationPrincipal Jwt jwt) {
        return settings.update(key, request.value(), Roles.actorOf(jwt));
    }

    @GetMapping("/audit-logs")
    @PreAuthorize(Roles.ADMIN_MANAGER)
    PageResponse<AuditLogResponse> auditLogs(@RequestParam(required = false) String entityType,
                                             @RequestParam(required = false) Long entityId,
                                             @RequestParam(required = false) String action,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "50") int size) {
        return PageResponse.of(audit.search(entityType, entityId, action, page, size), Function.identity());
    }
}
