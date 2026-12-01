package com.cowork.business.service;

import com.cowork.business.exception.ConflictException;
import com.cowork.dataaccess.entity.Booking;
import com.cowork.dto.Actor;
import com.cowork.dto.AvailabilityDtos.AvailableResource;
import com.cowork.dto.BookingDtos.AutoAssignRequest;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * FR-BOOK-01: hệ thống tự gán một vị trí còn trống. Không mở transaction ở đây: mỗi lần thử giữ chỗ là một transaction riêng
 * của {@link BookingService#hold}, nên vị trí vừa bị người khác lấy mất chỉ làm hỏng lần thử đó rồi thử vị trí tiếp theo.
 * Thứ tự thử xáo ngẫu nhiên để nhiều khách bấm cùng lúc không cùng tranh một bàn.
 */
@Service
public class AutoAssignService {

    /** Vị trí không còn đặt được nữa → thử vị trí khác; lỗi khác (voucher, liên hệ...) thì báo luôn. */
    private static final Set<String> TRY_NEXT = Set.of("SLOT_UNAVAILABLE", "RESOURCE_NOT_BOOKABLE", "RESOURCE_UNDER_MAINTENANCE");

    private final AvailabilityService availability;
    private final BookingService bookingService;

    public AutoAssignService(AvailabilityService availability, BookingService bookingService) {
        this.availability = availability;
        this.bookingService = bookingService;
    }

    public Booking hold(AutoAssignRequest request, Actor actor) {
        List<AvailableResource> candidates = new ArrayList<>(availability.search(request.branchId(), request.type(),
                request.startAt(), request.endAt(), request.partySize(), List.of()));
        Collections.shuffle(candidates);
        for (AvailableResource candidate : candidates) {
            try {
                return bookingService.hold(request.toHold(candidate.resourceId()), actor);
            } catch (ConflictException e) {
                if (!TRY_NEXT.contains(e.code())) {
                    throw e;
                }
            }
        }
        throw new ConflictException("NO_RESOURCE_AVAILABLE", "Không còn vị trí trống trong khung giờ này");
    }
}
