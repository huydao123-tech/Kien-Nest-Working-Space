package com.cowork.business.service;

import com.cowork.business.exception.ConflictException;
import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.enums.BookingChannel;
import com.cowork.dataaccess.enums.BookingStatus;
import com.cowork.dto.Actor;
import com.cowork.dto.BookingDtos.WalkInRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** UC13: đơn walk-in. Giữ chỗ, thu tiền và check-in chung một transaction: bước nào lỗi thì cả đơn không được tạo. */
@Service
@Transactional
public class FrontDeskService {

    private final BookingService bookingService;
    private final CounterPaymentService counterPayments;

    public FrontDeskService(BookingService bookingService, CounterPaymentService counterPayments) {
        this.bookingService = bookingService;
        this.counterPayments = counterPayments;
    }

    /** FR-OPS-01: cùng quy tắc chống trùng như đặt online. Chọn CASH / POS thì thu đủ tổng đơn ngay. */
    public Booking walkIn(WalkInRequest request, Actor actor) {
        Booking booking = bookingService.hold(request.booking(), actor, BookingChannel.WALK_IN);
        if (request.paymentMethod() != null && booking.getStatus() == BookingStatus.HELD) {
            booking = counterPayments.collect(booking.getId(), request.paymentMethod(), booking.getOutstanding(), actor);
        }
        if (request.checkInNow()) {
            if (booking.getStatus() != BookingStatus.CONFIRMED) {
                throw new ConflictException("BOOKING_NOT_PAID", "Phải thu tiền trước khi check-in");
            }
            booking = bookingService.checkIn(booking.getId(), actor);
        }
        return booking;
    }
}
