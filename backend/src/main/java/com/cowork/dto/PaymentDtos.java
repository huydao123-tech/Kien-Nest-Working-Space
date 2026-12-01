package com.cowork.dto;

import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.entity.Invoice;
import com.cowork.dataaccess.entity.InvoiceLine;
import com.cowork.dataaccess.entity.Payment;
import com.cowork.dataaccess.enums.PaymentMethod;
import com.cowork.dataaccess.enums.PaymentStatus;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

/** Thanh toán và biên lai (UC04, UC16). */
public final class PaymentDtos {

    private PaymentDtos() {
    }

    public record InitiatePaymentRequest(@NotNull PaymentMethod method) {
    }

    /** FR-PAY-09: thu tại quầy. {@code amount} phải đúng số đơn đang cần trả. */
    public record CounterPaymentRequest(@NotNull PaymentMethod method, @Min(1) long amount) {
    }

    /** {@code bookingId} rỗng khi mua gói thành viên, {@code membershipPassId} rỗng khi trả cho đơn. */
    public record PaymentResponse(Long paymentId, Long bookingId, Long membershipPassId, long amount, PaymentMethod method,
                                  PaymentStatus status, String gatewayTransactionId, String checkoutUrl, LocalDateTime createdAt) {

        public static PaymentResponse from(Payment p) {
            return new PaymentResponse(p.getId(), p.getBooking() == null ? null : p.getBooking().getId(),
                    p.getMembershipPass() == null ? null : p.getMembershipPass().getId(), p.getAmount(), p.getMethod(),
                    p.getStatus(), p.getGatewayTransactionId(), p.getCheckoutUrl(), p.getCreatedAt());
        }
    }

    public record InvoiceLineResponse(int lineNo, String description, int quantity, long unitPrice, long amount) {

        private static InvoiceLineResponse from(InvoiceLine l) {
            return new InvoiceLineResponse(l.getLineNo(), l.getDescription(), l.getQuantity(), l.getUnitPrice(), l.getAmount());
        }
    }

    public record InvoiceResponse(Long id, String invoiceNo, String bookingCode, String customerName, long totalAmount,
                                  long paidAmount, LocalDateTime issuedAt, List<InvoiceLineResponse> lines) {

        /** Đọc đơn và khách qua giao dịch (LAZY): gọi trong transaction của service. */
        public static InvoiceResponse from(Invoice i) {
            Booking b = i.getBooking();
            return new InvoiceResponse(i.getId(), i.getInvoiceNo(), b.getCode(), b.getCustomer().getContact().fullName(),
                    i.getTotalAmount(), b.getPaidAmount(), i.getIssuedAt(),
                    i.getLines().stream().map(InvoiceLineResponse::from).sorted(Comparator.comparingInt(InvoiceLineResponse::lineNo)).toList());
        }
    }
}
