package com.cowork.dto;

import com.cowork.dataaccess.enums.ResourceTypeCode;

import java.time.LocalDate;
import java.util.List;

/** Báo cáo (UC22). Tỷ lệ là số thập phân 0–1. */
public final class ReportDtos {

    private ReportDtos() {
    }

    public record RateRow(String label, long usedMinutes, long availableMinutes, double rate) {
    }

    /** Một ô heatmap: thứ trong tuần (1 = thứ Hai) × giờ trong ngày. */
    public record HeatCell(int dayOfWeek, int hour, long usedMinutes, long availableMinutes, double rate) {
    }

    /** FR-RPT-01. */
    public record OccupancyReport(LocalDate from, LocalDate to, ResourceTypeCode type, long usedMinutes, long availableMinutes,
                                  double rate, List<RateRow> byType, List<RateRow> byDate, List<HeatCell> heatmap) {
    }

    public record AmountRow(String label, long amount) {
    }

    /**
     * FR-RPT-02. {@code gross}: khoản phải thu theo nguồn; {@code net} = gross + bán gói − giảm giá − khấu trừ gói − hoàn tiền.
     * Đền bù bằng voucher / đồ uống không trừ tiền mặt nên chỉ liệt kê, không trừ vào net; đền bù hoàn tiền đã nằm ở hoàn tiền.
     */
    public record RevenueReport(LocalDate from, LocalDate to, List<AmountRow> bySource, long gross, long voucherDiscount,
                                long membershipDeduction, long refunds, long membershipSales, long compensationVouchers,
                                long collected, long net, List<AmountRow> byDate) {
    }

    /** FR-RPT-03. */
    public record OperationsReport(LocalDate from, LocalDate to, int bookings, int walkIns, double walkInRate, int noShows,
                                   double noShowRate, int overstays, int cancelled, int tickets, int resolvedTickets,
                                   Double averageResolutionMinutes, List<AmountRow> ticketsByCategory) {
    }

    public record VoucherRow(String code, String name, long redemptions, long discount) {
    }

    public record MembershipRow(String planName, long passesSold, long minutesUsed) {
    }

    /** FR-RPT-04. */
    public record PromotionReport(LocalDate from, LocalDate to, List<VoucherRow> vouchers, List<MembershipRow> memberships) {
    }
}
