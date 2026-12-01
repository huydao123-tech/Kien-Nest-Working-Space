package com.cowork.business.service;

import com.cowork.business.exception.NotFoundException;
import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.entity.BookingCharge;
import com.cowork.dataaccess.entity.Invoice;
import com.cowork.dataaccess.entity.InvoiceLine;
import com.cowork.dataaccess.enums.BookingStatus;
import com.cowork.dataaccess.repository.InvoiceRepository;
import com.cowork.dto.PaymentDtos.InvoiceResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * FR-PAY-04, FR-OPS-05: biên lai của đơn. Lập khi đơn được xác nhận, cập nhật lại theo các khoản phát sinh cho tới khi
 * đơn hoàn tất. Hóa đơn điện tử qua nhà cung cấp được cấp phép chưa tích hợp ({@code e_invoice_lookup_code} để rỗng).
 */
@Service
@Transactional
public class InvoiceService {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy");
    private static final Set<BookingStatus> BILLABLE = EnumSet.of(BookingStatus.CONFIRMED, BookingStatus.CHECKED_IN,
            BookingStatus.OVERSTAY, BookingStatus.CHECKED_OUT, BookingStatus.COMPLETED, BookingStatus.NO_SHOW);

    private final InvoiceRepository invoices;
    private final Clock clock;

    public InvoiceService(InvoiceRepository invoices, Clock clock) {
        this.invoices = invoices;
        this.clock = clock;
    }

    /** Lập hoặc cập nhật biên lai theo các khoản hiện tại của đơn. Đơn chưa xác nhận / đã hủy thì không lập. */
    public void sync(Booking booking) {
        if (!BILLABLE.contains(booking.getStatus())) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        Invoice invoice = invoices.findByBooking(booking.getId()).orElseGet(() -> {
            Invoice created = new Invoice(booking, String.format("INV-%d-%06d", now.getYear(), booking.getId()), 0, null);
            created.setIssuedAt(now);
            return created;
        });
        invoice.setTotalAmount(booking.getTotal().amount());
        syncLines(invoice, booking);
        invoices.save(invoice);
    }

    /** Biên lai để xem / in (nơi gọi đã kiểm quyền xem đơn). Đơn xác nhận trước khi có chức năng này thì lập ngay lúc xem. */
    public InvoiceResponse of(Booking booking) {
        sync(booking);
        return invoices.findByBooking(booking.getId()).map(InvoiceResponse::from)
                .orElseThrow(() -> new NotFoundException("Biên lai của đơn", booking.getCode()));
    }

    /** Sửa từng dòng tại chỗ thay vì xóa hết rồi thêm lại: Hibernate chạy INSERT trước DELETE nên sẽ trùng uq_invoice_line. */
    private static void syncLines(Invoice invoice, Booking booking) {
        List<BookingCharge> charges = booking.getCharges();
        for (int i = 0; i < charges.size(); i++) {
            BookingCharge charge = charges.get(i);
            long amount = charge.getType().isDeduction() ? -charge.getAmount() : charge.getAmount();
            String description = describe(charge, booking);
            if (i < invoice.getLines().size()) {
                InvoiceLine line = invoice.getLines().get(i);
                line.setDescription(description);
                line.setUnitPrice(amount);
                line.setAmount(amount);
            } else {
                invoice.getLines().add(new InvoiceLine(invoice, i + 1, description, 1, amount, amount));
            }
        }
        while (invoice.getLines().size() > charges.size()) {
            invoice.getLines().remove(invoice.getLines().size() - 1);
        }
    }

    private static String describe(BookingCharge charge, Booking booking) {
        String name = switch (charge.getType()) {
            case RENTAL -> "Thuê " + booking.getResource().getName() + " (" + booking.getResource().getCode() + ")";
            case ADDON -> "Thiết bị thuê kèm";
            case EXTENSION -> "Gia hạn";
            case OVERSTAY_SURCHARGE -> "Phụ phí quá giờ";
            case SERVICE -> "Dịch vụ tại chỗ";
            case SWAP_DIFFERENCE -> "Chênh lệch đổi chỗ";
            case VOUCHER_DISCOUNT -> "Giảm giá voucher";
            case MEMBERSHIP_DEDUCTION -> "Khấu trừ giờ gói thành viên";
        };
        return name + ", " + TIME.format(charge.getStartAt()) + " – " + TIME.format(charge.getEndAt());
    }
}
