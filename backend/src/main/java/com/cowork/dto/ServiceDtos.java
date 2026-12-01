package com.cowork.dto;

import com.cowork.dataaccess.entity.Compensation;
import com.cowork.dataaccess.entity.MenuItem;
import com.cowork.dataaccess.entity.ServiceOrder;
import com.cowork.dataaccess.entity.ServiceOrderItem;
import com.cowork.dataaccess.entity.Ticket;
import com.cowork.dataaccess.entity.TicketAttachment;
import com.cowork.dataaccess.enums.CompensationStatus;
import com.cowork.dataaccess.enums.CompensationType;
import com.cowork.dataaccess.enums.ServiceOrderStatus;
import com.cowork.dataaccess.enums.TicketCategory;
import com.cowork.dataaccess.enums.TicketPriority;
import com.cowork.dataaccess.enums.TicketStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

/** Dịch vụ tại chỗ, sự cố, đền bù (UC10, UC11, UC17, UC18). */
public final class ServiceDtos {

    private ServiceDtos() {
    }

    // ---------------- gọi món ----------------

    public record MenuEntry(Long id, String category, String name, long price, boolean drink) {

        public static MenuEntry from(MenuItem m) {
            return new MenuEntry(m.getId(), m.getCategory().getName(), m.getName(), m.getPrice(), m.isDrink());
        }
    }

    public record OrderLineRequest(@NotNull Long menuItemId, @Min(1) int quantity) {
    }

    public record PlaceOrderRequest(@NotEmpty List<@Valid @NotNull OrderLineRequest> items, @Size(max = 500) String note) {
    }

    public record RejectRequest(@NotBlank @Size(max = 255) String reason) {
    }

    public record OrderLineResponse(String name, int quantity, long unitPrice, boolean freeDrink) {

        private static OrderLineResponse from(ServiceOrderItem i) {
            return new OrderLineResponse(i.getMenuItem().getName(), i.getQuantity(), i.getUnitPrice(), i.isFreeDrink());
        }
    }

    public record ServiceOrderResponse(Long id, Long bookingId, String bookingCode, String resourceCode, ServiceOrderStatus status,
                                       String note, String rejectReason, long total, LocalDateTime createdAt,
                                       List<OrderLineResponse> items) {

        /** Đọc món, đơn, vị trí qua giao dịch (LAZY): gọi trong transaction của service. */
        public static ServiceOrderResponse from(ServiceOrder o) {
            List<OrderLineResponse> lines = o.getItems().stream().map(OrderLineResponse::from).toList();
            long total = lines.stream().mapToLong(l -> l.unitPrice() * l.quantity()).sum();
            return new ServiceOrderResponse(o.getId(), o.getBooking().getId(), o.getBooking().getCode(),
                    o.getBooking().getResource().getCode(), o.getStatus(), o.getNote(), o.getRejectReason(), total,
                    o.getCreatedAt(), lines);
        }
    }

    // ---------------- ticket ----------------

    /** Khách gửi kèm {@code bookingId}; nhân viên có thể báo thẳng theo {@code resourceId}. */
    public record CreateTicketRequest(Long bookingId, Long resourceId, @NotNull TicketCategory category,
                                      @NotBlank @Size(max = 2000) String description) {
    }

    public record AssignTicketRequest(@NotNull Long staffId) {
    }

    /** {@code resolution} bắt buộc khi chuyển RESOLVED. */
    public record UpdateTicketRequest(TicketStatus status, TicketPriority priority, @Size(max = 500) String resolution) {
    }

    public record TicketResponse(Long id, Long bookingId, Long resourceId, String resourceCode, TicketCategory category,
                                 TicketPriority priority, TicketStatus status, String description, String resolution,
                                 Long assigneeId, String assigneeName, LocalDateTime createdAt, LocalDateTime resolvedAt,
                                 List<String> attachments) {

        public static TicketResponse from(Ticket t) {
            return new TicketResponse(t.getId(), t.getBooking() == null ? null : t.getBooking().getId(), t.getResource().getId(),
                    t.getResource().getCode(), t.getCategory(), t.getPriority(), t.getStatus(), t.getDescription(), t.getResolution(),
                    t.getAssignee() == null ? null : t.getAssignee().getId(),
                    t.getAssignee() == null ? null : t.getAssignee().getFullName(), t.getCreatedAt(), t.getResolvedAt(),
                    t.getAttachments().stream().map(TicketAttachment::getUrl).toList());
        }
    }

    // ---------------- đền bù ----------------

    /** {@code value}: số cốc (FREE_DRINK), số tiền VND (VOUCHER, REFUND) hoặc số phút (FREE_MINUTES). */
    public record CompensationRequest(@NotNull Long bookingId, Long ticketId, @NotNull CompensationType type, @Min(1) long value,
                                      @NotBlank @Size(max = 500) String reason) {
    }

    public record CompensationResponse(Long id, Long bookingId, String bookingCode, Long ticketId, CompensationType type, long value,
                                       String voucherCode, CompensationStatus status, String reason, String createdBy,
                                       String approvedBy, LocalDateTime createdAt) {

        public static CompensationResponse from(Compensation c) {
            return new CompensationResponse(c.getId(), c.getBooking().getId(), c.getBooking().getCode(),
                    c.getTicket() == null ? null : c.getTicket().getId(), c.getType(), c.getValue(),
                    c.getVoucher() == null ? null : c.getVoucher().getCode(), c.getStatus(), c.getReason(),
                    c.getCreatedBy().getFullName(), c.getApprovedBy() == null ? null : c.getApprovedBy().getFullName(), c.getCreatedAt());
        }
    }
}
