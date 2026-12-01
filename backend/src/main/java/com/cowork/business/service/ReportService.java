package com.cowork.business.service;

import com.cowork.business.exception.DomainException;
import com.cowork.business.exception.NotFoundException;
import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.entity.BookingCharge;
import com.cowork.dataaccess.entity.Branch;
import com.cowork.dataaccess.entity.Compensation;
import com.cowork.dataaccess.entity.MembershipUsage;
import com.cowork.dataaccess.entity.Payment;
import com.cowork.dataaccess.entity.SpaceResource;
import com.cowork.dataaccess.entity.Ticket;
import com.cowork.dataaccess.entity.VoucherRedemption;
import com.cowork.dataaccess.enums.BookingChannel;
import com.cowork.dataaccess.enums.BookingStatus;
import com.cowork.dataaccess.enums.ChargeType;
import com.cowork.dataaccess.enums.CompensationType;
import com.cowork.dataaccess.enums.ResourceTypeCode;
import com.cowork.dataaccess.repository.BookingRepository;
import com.cowork.dataaccess.repository.BranchRepository;
import com.cowork.dataaccess.repository.CompensationRepository;
import com.cowork.dataaccess.repository.MembershipUsageRepository;
import com.cowork.dataaccess.repository.PaymentRepository;
import com.cowork.dataaccess.repository.RefundRepository;
import com.cowork.dataaccess.repository.SpaceResourceRepository;
import com.cowork.dataaccess.repository.TicketRepository;
import com.cowork.dataaccess.repository.VoucherRedemptionRepository;
import com.cowork.dataaccess.valueobject.TimeRange;
import com.cowork.dto.Actor;
import com.cowork.dto.ReportDtos.AmountRow;
import com.cowork.dto.ReportDtos.HeatCell;
import com.cowork.dto.ReportDtos.MembershipRow;
import com.cowork.dto.ReportDtos.OccupancyReport;
import com.cowork.dto.ReportDtos.OperationsReport;
import com.cowork.dto.ReportDtos.PromotionReport;
import com.cowork.dto.ReportDtos.RateRow;
import com.cowork.dto.ReportDtos.RevenueReport;
import com.cowork.dto.ReportDtos.VoucherRow;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * UC22: báo cáo của một chi nhánh trong khoảng ngày [from, to] (tính cả ngày cuối), tối đa {@value #MAX_DAYS} ngày.
 * Đọc thẳng bảng nghiệp vụ; khoảng ngày bị giới hạn để báo cáo không làm chậm luồng đặt chỗ.
 */
@Service
@Transactional(readOnly = true)
public class ReportService {

    private static final int MAX_DAYS = 92;
    private static final int HOURS_PER_DAY = 24;
    private static final int MINUTES_PER_HOUR = 60;
    /** FR-RPT-01: giờ đã sử dụng = đơn khách thật sự có mặt. */
    private static final Set<BookingStatus> USED = EnumSet.of(BookingStatus.CHECKED_IN, BookingStatus.OVERSTAY,
            BookingStatus.CHECKED_OUT, BookingStatus.COMPLETED);
    /** Đơn có doanh thu: đã xác nhận trở đi, không tính đơn hủy / hoàn. */
    private static final Set<BookingStatus> BILLED = EnumSet.of(BookingStatus.CONFIRMED, BookingStatus.CHECKED_IN,
            BookingStatus.OVERSTAY, BookingStatus.CHECKED_OUT, BookingStatus.COMPLETED, BookingStatus.NO_SHOW);
    private static final Set<BookingStatus> REAL = EnumSet.of(BookingStatus.CONFIRMED, BookingStatus.CHECKED_IN,
            BookingStatus.OVERSTAY, BookingStatus.CHECKED_OUT, BookingStatus.COMPLETED, BookingStatus.NO_SHOW, BookingStatus.CANCELLED);

    private final BranchRepository branches;
    private final SpaceResourceRepository resources;
    private final BookingRepository bookings;
    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final CompensationRepository compensations;
    private final TicketRepository tickets;
    private final VoucherRedemptionRepository redemptions;
    private final MembershipUsageRepository usages;

    public ReportService(BranchRepository branches, SpaceResourceRepository resources, BookingRepository bookings,
                         PaymentRepository payments, RefundRepository refunds, CompensationRepository compensations,
                         TicketRepository tickets, VoucherRedemptionRepository redemptions, MembershipUsageRepository usages) {
        this.branches = branches;
        this.resources = resources;
        this.bookings = bookings;
        this.payments = payments;
        this.refunds = refunds;
        this.compensations = compensations;
        this.tickets = tickets;
        this.redemptions = redemptions;
        this.usages = usages;
    }

    /** FR-RPT-01: tỷ lệ lấp đầy = phút đã sử dụng / phút mở cửa × số vị trí. {@code type} rỗng = mọi loại. */
    public OccupancyReport occupancy(Long branchId, LocalDate from, LocalDate to, ResourceTypeCode type, Actor actor) {
        Branch branch = require(branchId, from, to, actor);
        List<SpaceResource> scope = resources.findInBranch(branchId).stream().filter(r -> type == null || r.getType() == type).toList();
        List<Booking> used = find(branchId, from, to).stream()
                .filter(b -> USED.contains(b.getStatus()))
                .filter(b -> type == null || b.getResource().getType() == type)
                .toList();

        long openPerDay = Duration.between(branch.getOpenTime(), branch.getCloseTime()).toMinutes();
        long days = ChronoUnit.DAYS.between(from, to) + 1;
        Map<ResourceTypeCode, Long> usedByType = new TreeMap<>();
        Map<LocalDate, Long> usedByDate = new TreeMap<>();
        long[][] usedCells = new long[8][HOURS_PER_DAY];
        for (Booking b : used) {
            usedByType.merge(b.getResource().getType(), b.getPeriod().duration().toMinutes(), Long::sum);
            usedByDate.merge(b.getPeriod().startAt().toLocalDate(), b.getPeriod().duration().toMinutes(), Long::sum);
            addToCells(usedCells, b.getPeriod());
        }
        long totalUsed = usedByType.values().stream().mapToLong(Long::longValue).sum();
        long totalAvailable = openPerDay * days * scope.size();

        Map<ResourceTypeCode, Long> countByType = new TreeMap<>();
        scope.forEach(r -> countByType.merge(r.getType(), 1L, Long::sum));
        List<RateRow> byType = countByType.entrySet().stream()
                .map(e -> rate(e.getKey().name(), usedByType.getOrDefault(e.getKey(), 0L), openPerDay * days * e.getValue()))
                .toList();
        List<RateRow> byDate = new ArrayList<>();
        long[] dayCount = new long[8];
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            byDate.add(rate(d.toString(), usedByDate.getOrDefault(d, 0L), openPerDay * scope.size()));
            dayCount[d.getDayOfWeek().getValue()]++;
        }
        return new OccupancyReport(from, to, type, totalUsed, totalAvailable, ratio(totalUsed, totalAvailable), byType, byDate,
                heatmap(branch, usedCells, dayCount, scope.size()));
    }

    private static List<HeatCell> heatmap(Branch branch, long[][] usedCells, long[] dayCount, int resourceCount) {
        List<HeatCell> cells = new ArrayList<>();
        int firstHour = branch.getOpenTime().getHour();
        int lastHour = branch.getCloseTime().getMinute() == 0 ? branch.getCloseTime().getHour() - 1 : branch.getCloseTime().getHour();
        for (int day = 1; day <= 7; day++) {
            for (int hour = firstHour; hour <= lastHour; hour++) {
                long available = dayCount[day] * resourceCount * MINUTES_PER_HOUR;
                cells.add(new HeatCell(day, hour, usedCells[day][hour], available, ratio(usedCells[day][hour], available)));
            }
        }
        return cells;
    }

    /** Cắt khung giờ của đơn vào từng ô (thứ, giờ). */
    private static void addToCells(long[][] cells, TimeRange period) {
        LocalDateTime cursor = period.startAt();
        while (cursor.isBefore(period.endAt())) {
            LocalDateTime nextHour = cursor.truncatedTo(ChronoUnit.HOURS).plusHours(1);
            LocalDateTime end = nextHour.isBefore(period.endAt()) ? nextHour : period.endAt();
            cells[cursor.getDayOfWeek().getValue()][cursor.getHour()] += Duration.between(cursor, end).toMinutes();
            cursor = end;
        }
    }

    /** FR-RPT-02: doanh thu ghi theo ngày sử dụng (giờ bắt đầu đơn); hoàn tiền, thu tiền ghi theo ngày phát sinh. */
    public RevenueReport revenue(Long branchId, LocalDate from, LocalDate to, Actor actor) {
        require(branchId, from, to, actor);
        LocalDateTime start = from.atStartOfDay();
        LocalDateTime end = to.plusDays(1).atStartOfDay();
        Map<ChargeType, Long> byType = new TreeMap<>();
        Map<LocalDate, Long> byDate = new TreeMap<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            byDate.put(d, 0L);
        }
        for (Booking b : find(branchId, from, to)) {
            if (!BILLED.contains(b.getStatus())) {
                continue;
            }
            for (BookingCharge c : b.getCharges()) {
                byType.merge(c.getType(), c.getAmount(), Long::sum);
            }
            byDate.merge(b.getPeriod().startAt().toLocalDate(), b.getTotal().amount(), Long::sum);
        }
        List<AmountRow> bySource = byType.entrySet().stream()
                .filter(e -> !e.getKey().isDeduction())
                .map(e -> new AmountRow(e.getKey().name(), e.getValue())).toList();
        long gross = bySource.stream().mapToLong(AmountRow::amount).sum();
        long voucher = byType.getOrDefault(ChargeType.VOUCHER_DISCOUNT, 0L);
        long membership = byType.getOrDefault(ChargeType.MEMBERSHIP_DEDUCTION, 0L);
        long refunded = refunds.sumRefundedBetween(branchId, start, end);
        long passSales = payments.findPassSalesBetween(start, end).stream().mapToLong(Payment::getAmount).sum();
        long compensated = compensations.findApprovedBetween(branchId, start, end).stream()
                .filter(c -> c.getType() == CompensationType.VOUCHER).mapToLong(Compensation::getValue).sum();
        long collected = payments.sumCollectedBetween(branchId, start, end);
        return new RevenueReport(from, to, bySource, gross, voucher, membership, refunded, passSales, compensated, collected,
                gross + passSales - voucher - membership - refunded,
                byDate.entrySet().stream().map(e -> new AmountRow(e.getKey().toString(), e.getValue())).toList());
    }

    /** FR-RPT-03. */
    public OperationsReport operations(Long branchId, LocalDate from, LocalDate to, Actor actor) {
        require(branchId, from, to, actor);
        List<Booking> real = find(branchId, from, to).stream().filter(b -> REAL.contains(b.getStatus())).toList();
        int walkIns = count(real, b -> b.getChannel() == BookingChannel.WALK_IN);
        int noShows = count(real, b -> b.getStatus() == BookingStatus.NO_SHOW);
        int overstays = count(real, b -> b.getStatusHistory().stream().anyMatch(h -> h.getToStatus() == BookingStatus.OVERSTAY)
                || b.sumOf(ChargeType.OVERSTAY_SURCHARGE).isPositive());
        int cancelled = count(real, b -> b.getStatus() == BookingStatus.CANCELLED);
        List<Ticket> created = tickets.findCreatedBetween(branchId, from.atStartOfDay(), to.plusDays(1).atStartOfDay());
        List<Ticket> resolved = created.stream().filter(t -> t.getResolvedAt() != null).toList();
        Double average = resolved.isEmpty() ? null
                : resolved.stream().mapToLong(t -> Duration.between(t.getCreatedAt(), t.getResolvedAt()).toMinutes()).average().orElse(0);
        Map<String, Long> byCategory = new TreeMap<>();
        created.forEach(t -> byCategory.merge(t.getCategory().name(), 1L, Long::sum));
        return new OperationsReport(from, to, real.size(), walkIns, ratio(walkIns, real.size()), noShows, ratio(noShows, real.size()),
                overstays, cancelled, created.size(), resolved.size(), average,
                byCategory.entrySet().stream().map(e -> new AmountRow(e.getKey(), e.getValue())).toList());
    }

    /** FR-RPT-04: voucher và gói thành viên. Số gói bán tính toàn hệ thống vì gói dùng được ở mọi chi nhánh. */
    public PromotionReport promotions(Long branchId, LocalDate from, LocalDate to, Actor actor) {
        require(branchId, from, to, actor);
        LocalDateTime start = from.atStartOfDay();
        LocalDateTime end = to.plusDays(1).atStartOfDay();
        Map<String, VoucherRow> vouchers = new LinkedHashMap<>();
        for (VoucherRedemption r : redemptions.findUsedBetween(branchId, start, end)) {
            vouchers.merge(r.getVoucher().getCode(), new VoucherRow(r.getVoucher().getCode(), r.getVoucher().getName(), 1, r.getDiscountAmount()),
                    (a, b) -> new VoucherRow(a.code(), a.name(), a.redemptions() + b.redemptions(), a.discount() + b.discount()));
        }
        Map<String, MembershipRow> plans = new LinkedHashMap<>();
        for (Payment sale : payments.findPassSalesBetween(start, end)) {
            merge(plans, new MembershipRow(sale.getMembershipPass().getPlan().getName(), 1, 0));
        }
        for (MembershipUsage usage : usages.findUsedBetween(branchId, start, end)) {
            merge(plans, new MembershipRow(usage.getPass().getPlan().getName(), 0, usage.getMinutes()));
        }
        return new PromotionReport(from, to, List.copyOf(vouchers.values()), List.copyOf(plans.values()));
    }

    /** FR-RPT-05: mọi báo cáo trong một file Excel, mỗi báo cáo một sheet. */
    public byte[] exportExcel(Long branchId, LocalDate from, LocalDate to, Actor actor) {
        OccupancyReport occupancy = occupancy(branchId, from, to, null, actor);
        RevenueReport revenue = revenue(branchId, from, to, actor);
        OperationsReport operations = operations(branchId, from, to, actor);
        PromotionReport promotions = promotions(branchId, from, to, actor);
        XlsxWriter xlsx = new XlsxWriter();

        XlsxWriter.Sheet s = xlsx.sheet("Lấp đầy");
        s.row("Từ ngày", from.toString(), "Đến ngày", to.toString());
        s.row("Loại", "Phút sử dụng", "Phút khả dụng", "Tỷ lệ");
        occupancy.byType().forEach(r -> s.row(r.label(), r.usedMinutes(), r.availableMinutes(), r.rate()));
        s.row("Ngày", "Phút sử dụng", "Phút khả dụng", "Tỷ lệ");
        occupancy.byDate().forEach(r -> s.row(r.label(), r.usedMinutes(), r.availableMinutes(), r.rate()));

        XlsxWriter.Sheet m = xlsx.sheet("Doanh thu");
        m.row("Nguồn", "Số tiền (VND)");
        revenue.bySource().forEach(r -> m.row(r.label(), r.amount()));
        m.row("Tổng phải thu", revenue.gross());
        m.row("Giảm giá voucher", -revenue.voucherDiscount());
        m.row("Khấu trừ gói thành viên", -revenue.membershipDeduction());
        m.row("Hoàn tiền", -revenue.refunds());
        m.row("Bán gói thành viên", revenue.membershipSales());
        m.row("Doanh thu thuần", revenue.net());
        m.row("Tiền thực thu", revenue.collected());
        m.row("Voucher đền bù đã phát", revenue.compensationVouchers());
        m.row("Ngày", "Doanh thu");
        revenue.byDate().forEach(r -> m.row(r.label(), r.amount()));

        XlsxWriter.Sheet o = xlsx.sheet("Vận hành");
        o.row("Số đơn", operations.bookings());
        o.row("Walk-in", operations.walkIns());
        o.row("No-show", operations.noShows());
        o.row("Quá giờ", operations.overstays());
        o.row("Đã hủy", operations.cancelled());
        o.row("Ticket", operations.tickets());
        o.row("Ticket đã xử lý", operations.resolvedTickets());
        o.row("Thời gian xử lý TB (phút)", operations.averageResolutionMinutes() == null ? "-" : operations.averageResolutionMinutes());

        XlsxWriter.Sheet p = xlsx.sheet("Khuyến mãi");
        p.row("Voucher", "Tên", "Lượt dùng", "Tổng giảm");
        promotions.vouchers().forEach(v -> p.row(v.code(), v.name(), v.redemptions(), v.discount()));
        p.row("Gói thành viên", "Đã bán", "Phút đã dùng");
        promotions.memberships().forEach(r -> p.row(r.planName(), r.passesSold(), r.minutesUsed()));
        return xlsx.toBytes();
    }

    private static void merge(Map<String, MembershipRow> plans, MembershipRow row) {
        plans.merge(row.planName(), row, (a, b) -> new MembershipRow(a.planName(), a.passesSold() + b.passesSold(),
                a.minutesUsed() + b.minutesUsed()));
    }

    private static int count(List<Booking> list, Predicate<Booking> condition) {
        return (int) list.stream().filter(condition).count();
    }

    private List<Booking> find(Long branchId, LocalDate from, LocalDate to) {
        return bookings.findStartingBetween(branchId, from.atStartOfDay(), to.plusDays(1).atStartOfDay());
    }

    private Branch require(Long branchId, LocalDate from, LocalDate to, Actor actor) {
        BranchAccess.require(actor, branchId);
        if (to.isBefore(from)) {
            throw new DomainException("INVALID_TIME_RANGE", "Ngày kết thúc phải từ ngày bắt đầu trở đi");
        }
        if (ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
            throw new DomainException("REPORT_RANGE_TOO_LONG", "Báo cáo tối đa " + MAX_DAYS + " ngày");
        }
        return branches.findById(branchId).orElseThrow(() -> new NotFoundException("Chi nhánh", branchId));
    }

    private static RateRow rate(String label, long used, long available) {
        return new RateRow(label, used, available, ratio(used, available));
    }

    private static double ratio(long part, long whole) {
        return whole == 0 ? 0 : Math.round(10_000.0 * part / whole) / 10_000.0;
    }
}
