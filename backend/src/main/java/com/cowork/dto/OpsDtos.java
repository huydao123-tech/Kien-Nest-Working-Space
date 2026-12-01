package com.cowork.dto;

import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.entity.SpaceResource;
import com.cowork.dataaccess.entity.Zone;
import com.cowork.dataaccess.enums.BookingStatus;
import com.cowork.dataaccess.enums.ResourceTypeCode;

import java.time.LocalDateTime;
import java.util.List;

/** Màn hình vận hành (FR-OPS-03). */
public final class OpsDtos {

    private OpsDtos() {
    }

    /** Trạng thái vị trí ngay lúc này. */
    public enum LiveStatus {
        FREE,
        /** Có đơn giữ chỗ đang trong khung giờ. */
        HELD,
        /** Có đơn đã thanh toán trong khung giờ hoặc sắp tới. */
        RESERVED,
        OCCUPIED,
        ENDING_SOON,
        OVERSTAY,
        CLEANING,
        MAINTENANCE
    }

    public record LiveResource(Long id, String code, String name, ResourceTypeCode type, int capacity, Long zoneId, String zoneName,
                               Integer floor, Integer posX, Integer posY, LiveStatus status, LiveBooking booking) {

        public static LiveResource from(SpaceResource r, LiveStatus status, LiveBooking booking) {
            Zone z = r.getZone();
            return new LiveResource(r.getId(), r.getCode(), r.getName(), r.getType(), r.getCapacity(), z.getId(), z.getName(),
                    z.getFloor(), r.getPosX(), r.getPosY(), status, booking);
        }
    }

    /** NFR-09: số điện thoại bị che trên màn hình quầy. */
    public record LiveBooking(Long id, String code, String customerName, String maskedPhone, Long resourceId, String resourceCode,
                              LocalDateTime startAt, LocalDateTime endAt, BookingStatus status, long outstanding) {

        public static LiveBooking from(Booking b) {
            String phone = b.getCustomer().getContact().phone();
            String masked = phone.length() <= 3 ? "***" : "*".repeat(phone.length() - 3) + phone.substring(phone.length() - 3);
            return new LiveBooking(b.getId(), b.getCode(), b.getCustomer().getContact().fullName(), masked, b.getResource().getId(),
                    b.getResource().getCode(), b.getPeriod().startAt(), b.getPeriod().endAt(), b.getStatus(),
                    b.getOutstanding().amount());
        }
    }

    public record Dashboard(List<LiveResource> resources, List<LiveBooking> upcoming, List<LiveBooking> inUse,
                            List<LiveBooking> endingSoon, List<LiveBooking> overstay, List<LiveBooking> awaitingPayment,
                            int openOrders, int openTickets) {
    }
}
