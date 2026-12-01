package com.cowork.presentation.controller;

import com.cowork.business.service.ReportService;
import com.cowork.dataaccess.enums.ResourceTypeCode;
import com.cowork.dto.ReportDtos.OccupancyReport;
import com.cowork.dto.ReportDtos.OperationsReport;
import com.cowork.dto.ReportDtos.PromotionReport;
import com.cowork.dto.ReportDtos.RevenueReport;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/** UC22: báo cáo cho quản lý. */
@RestController
@RequestMapping("/api/reports")
@PreAuthorize(Roles.ADMIN_MANAGER)
class ReportController {

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final ReportService reports;

    ReportController(ReportService reports) {
        this.reports = reports;
    }

    @GetMapping("/occupancy")
    OccupancyReport occupancy(@RequestParam Long branchId,
                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                              @RequestParam(required = false) ResourceTypeCode type, @AuthenticationPrincipal Jwt jwt) {
        return reports.occupancy(branchId, from, to, type, Roles.actorOf(jwt));
    }

    @GetMapping("/revenue")
    RevenueReport revenue(@RequestParam Long branchId,
                          @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                          @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, @AuthenticationPrincipal Jwt jwt) {
        return reports.revenue(branchId, from, to, Roles.actorOf(jwt));
    }

    @GetMapping("/operations")
    OperationsReport operations(@RequestParam Long branchId,
                                @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, @AuthenticationPrincipal Jwt jwt) {
        return reports.operations(branchId, from, to, Roles.actorOf(jwt));
    }

    @GetMapping("/promotions")
    PromotionReport promotions(@RequestParam Long branchId,
                               @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                               @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, @AuthenticationPrincipal Jwt jwt) {
        return reports.promotions(branchId, from, to, Roles.actorOf(jwt));
    }

    /** FR-RPT-05: xuất Excel. PDF: giao diện báo cáo dùng chức năng in của trình duyệt. */
    @GetMapping("/export")
    ResponseEntity<byte[]> export(@RequestParam Long branchId,
                                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, @AuthenticationPrincipal Jwt jwt) {
        byte[] content = reports.exportExcel(branchId, from, to, Roles.actorOf(jwt));
        String disposition = ContentDisposition.attachment().filename("bao-cao-" + from + "-" + to + ".xlsx").build().toString();
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, disposition).header(HttpHeaders.CONTENT_TYPE, XLSX).body(content);
    }
}
