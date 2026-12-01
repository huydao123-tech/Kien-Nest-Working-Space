package com.cowork.presentation.controller;

import com.cowork.business.service.AccessService;
import com.cowork.business.service.AutoAssignService;
import com.cowork.business.service.BookingService.RescheduleResult;
import com.cowork.business.service.BookingService;
import com.cowork.business.service.CounterPaymentService;
import com.cowork.business.service.FrontDeskService;
import com.cowork.business.service.RelocationService;
import com.cowork.dataaccess.enums.BookingStatus;
import com.cowork.dataaccess.enums.PaymentMethod;
import com.cowork.dataaccess.valueobject.Money;
import com.cowork.dto.Actor;
import com.cowork.dto.AvailabilityDtos.AvailableResource;
import com.cowork.dto.BookingDtos.AutoAssignRequest;
import com.cowork.dto.BookingDtos.BookingFilter;
import com.cowork.dto.BookingDtos.BookingResponse;
import com.cowork.dto.BookingDtos.BookingSummary;
import com.cowork.dto.BookingDtos.CancelResponse;
import com.cowork.dto.BookingDtos.ExtendRequest;
import com.cowork.dto.BookingDtos.ExtensionQuote;
import com.cowork.dto.BookingDtos.HoldBookingRequest;
import com.cowork.dto.BookingDtos.KioskRequest;
import com.cowork.dto.BookingDtos.KioskResponse;
import com.cowork.dto.BookingDtos.PageResponse;
import com.cowork.dto.BookingDtos.QrRequest;
import com.cowork.dto.BookingDtos.RelocateRequest;
import com.cowork.dto.BookingDtos.RescheduleRequest;
import com.cowork.dto.BookingDtos.RescheduleResponse;
import com.cowork.dto.BookingDtos.SettleRequest;
import com.cowork.dto.BookingDtos.SwapRequest;
import com.cowork.dto.BookingDtos.WalkInRequest;
import com.cowork.dto.BookingDtos.WifiResponse;
import com.cowork.dto.PaymentDtos.InvoiceResponse;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api")
class BookingController {

    private final BookingService bookingService;
    private final AutoAssignService autoAssignService;
    private final FrontDeskService frontDeskService;
    private final CounterPaymentService counterPaymentService;
    private final RelocationService relocationService;
    private final AccessService accessService;

    BookingController(BookingService bookingService, AutoAssignService autoAssignService, FrontDeskService frontDeskService,
                      CounterPaymentService counterPaymentService, RelocationService relocationService, AccessService accessService) {
        this.bookingService = bookingService;
        this.autoAssignService = autoAssignService;
        this.frontDeskService = frontDeskService;
        this.counterPaymentService = counterPaymentService;
        this.relocationService = relocationService;
        this.accessService = accessService;
    }

    /** UC03: công khai. Gửi kèm token khách thì đơn thuộc tài khoản đó và được dùng giờ membership. */
    @PostMapping("/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    BookingResponse hold(@Valid @RequestBody HoldBookingRequest request, @AuthenticationPrincipal Jwt jwt) {
        return BookingResponse.from(bookingService.hold(request, Roles.actorOf(jwt)));
    }

    /** FR-BOOK-01: công khai như {@link #hold}, hệ thống tự gán vị trí còn trống. */
    @PostMapping("/bookings/auto-assign")
    @ResponseStatus(HttpStatus.CREATED)
    BookingResponse autoAssign(@Valid @RequestBody AutoAssignRequest request, @AuthenticationPrincipal Jwt jwt) {
        return BookingResponse.from(autoAssignService.hold(request, Roles.actorOf(jwt)));
    }

    /** FR-OPS-01: lễ tân tạo đơn walk-in. */
    @PostMapping("/walk-ins")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.FRONT_DESK)
    BookingResponse walkIn(@Valid @RequestBody WalkInRequest request, @AuthenticationPrincipal Jwt jwt) {
        return BookingResponse.from(frontDeskService.walkIn(request, Roles.actorOf(jwt)));
    }

    @GetMapping("/bookings/{id}")
    @PreAuthorize(Roles.FRONT_DESK_OR_CUSTOMER)
    BookingResponse get(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return BookingResponse.from(bookingService.get(id, Roles.actorOf(jwt)));
    }

    /** Nhân viên quầy xem đơn của chi nhánh mình, lọc theo khách, mã đơn (FR-OPS-02), trạng thái, giờ bắt đầu. */
    @GetMapping("/bookings")
    @PreAuthorize(Roles.FRONT_DESK)
    PageResponse<BookingSummary> search(@RequestParam(required = false) Long customerId,
                                        @RequestParam(required = false) String phone,
                                        @RequestParam(required = false) String code,
                                        @RequestParam(required = false) BookingStatus status,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "20") int size,
                                        @AuthenticationPrincipal Jwt jwt) {
        BookingFilter filter = new BookingFilter(customerId, phone, status, from, to, code, Roles.actorOf(jwt).branchId());
        return PageResponse.of(bookingService.search(filter, page, size), BookingSummary::from);
    }

    /** "Đơn của tôi" — khách đã đăng nhập. */
    @GetMapping("/me/bookings")
    @PreAuthorize(Roles.CUSTOMER)
    PageResponse<BookingSummary> mine(@RequestParam(required = false) BookingStatus status,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "20") int size,
                                      @AuthenticationPrincipal Jwt jwt) {
        return PageResponse.of(bookingService.listMine(Roles.actorOf(jwt), status, page, size), BookingSummary::from);
    }

    @PostMapping("/bookings/{id}/cancel")
    @PreAuthorize(Roles.FRONT_DESK_OR_CUSTOMER)
    CancelResponse cancel(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        Actor actor = Roles.actorOf(jwt);
        Money refund = bookingService.cancel(id, actor);
        return new CancelResponse(id, bookingService.get(id, actor).getStatus(), refund.amount());
    }

    @PostMapping("/bookings/{id}/reschedule")
    @PreAuthorize(Roles.FRONT_DESK_OR_CUSTOMER)
    RescheduleResponse reschedule(@PathVariable Long id, @Valid @RequestBody RescheduleRequest request,
                                  @AuthenticationPrincipal Jwt jwt) {
        RescheduleResult result = bookingService.reschedule(id, request, Roles.actorOf(jwt));
        return new RescheduleResponse(BookingResponse.from(result.booking()), result.paymentRequired(),
                result.amountDue().amount(), result.refund().amount());
    }

    @PostMapping("/bookings/{id}/extend")
    @PreAuthorize(Roles.FRONT_DESK_OR_CUSTOMER)
    BookingResponse extend(@PathVariable Long id, @Valid @RequestBody ExtendRequest request, @AuthenticationPrincipal Jwt jwt) {
        return BookingResponse.from(bookingService.extend(id, request.newEndAt(), Roles.actorOf(jwt)));
    }

    /** FR-CHK-04: báo giá gia hạn trước khi xác nhận. */
    @GetMapping("/bookings/{id}/extension-quote")
    @PreAuthorize(Roles.FRONT_DESK_OR_CUSTOMER)
    ExtensionQuote extensionQuote(@PathVariable Long id,
                                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime newEndAt,
                                  @AuthenticationPrincipal Jwt jwt) {
        return bookingService.quoteExtension(id, newEndAt, Roles.actorOf(jwt));
    }

    /** FR-CHK-05, FR-PAY-07: vị trí cùng loại còn trống cho đơn. */
    @GetMapping("/bookings/{id}/alternatives")
    @PreAuthorize(Roles.FRONT_DESK_OR_CUSTOMER)
    List<AvailableResource> alternatives(@PathVariable Long id,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime untilAt,
                                         @AuthenticationPrincipal Jwt jwt) {
        return relocationService.alternatives(id, untilAt, Roles.actorOf(jwt));
    }

    /** BR-11: tiền về trễ, khách chọn chỗ tương đương thay cho hoàn tiền. */
    @PostMapping("/bookings/{id}/relocate")
    @PreAuthorize(Roles.FRONT_DESK_OR_CUSTOMER)
    BookingResponse relocate(@PathVariable Long id, @Valid @RequestBody RelocateRequest request, @AuthenticationPrincipal Jwt jwt) {
        return BookingResponse.from(relocationService.relocate(id, request.resourceId(), Roles.actorOf(jwt)));
    }

    /** FR-OPS-04: đổi chỗ Swap / Upgrade tại quầy. */
    @PostMapping("/bookings/{id}/swap")
    @PreAuthorize(Roles.FRONT_DESK)
    BookingResponse swap(@PathVariable Long id, @Valid @RequestBody SwapRequest request, @AuthenticationPrincipal Jwt jwt) {
        return BookingResponse.from(relocationService.swap(id, request, Roles.actorOf(jwt)));
    }

    @GetMapping("/bookings/{id}/wifi")
    @PreAuthorize(Roles.FRONT_DESK_OR_CUSTOMER)
    WifiResponse wifi(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        Long bookingId = bookingService.get(id, Roles.actorOf(jwt)).getId();
        return accessService.activeWifi(bookingId).map(w -> new WifiResponse(w.getUsername(), w.getPassword())).orElse(null);
    }

    @GetMapping("/bookings/{id}/invoice")
    @PreAuthorize(Roles.FRONT_DESK_OR_CUSTOMER)
    InvoiceResponse invoice(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return bookingService.invoice(id, Roles.actorOf(jwt));
    }

    @PostMapping("/bookings/{id}/settle")
    @PreAuthorize(Roles.FRONT_DESK)
    BookingResponse settle(@PathVariable Long id, @Valid @RequestBody SettleRequest request, @AuthenticationPrincipal Jwt jwt) {
        PaymentMethod method = request.method() == null ? PaymentMethod.CASH : request.method();
        return BookingResponse.from(counterPaymentService.collect(id, method, Money.vnd(request.amount()), Roles.actorOf(jwt)));
    }

    @PostMapping("/check-ins")
    @PreAuthorize(Roles.FRONT_DESK)
    BookingResponse checkIn(@Valid @RequestBody QrRequest request, @AuthenticationPrincipal Jwt jwt) {
        return BookingResponse.from(bookingService.checkIn(request.qrToken(), Roles.actorOf(jwt).branchId()));
    }

    /** FR-OPS-02: check-in hộ theo đơn khi khách không có QR. */
    @PostMapping("/bookings/{id}/check-in")
    @PreAuthorize(Roles.FRONT_DESK)
    BookingResponse checkInById(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return BookingResponse.from(bookingService.checkIn(id, Roles.actorOf(jwt)));
    }

    @PostMapping("/check-outs")
    @PreAuthorize(Roles.FRONT_DESK)
    BookingResponse checkOut(@Valid @RequestBody QrRequest request, @AuthenticationPrincipal Jwt jwt) {
        return BookingResponse.from(bookingService.checkOut(request.qrToken(), Roles.actorOf(jwt).branchId()));
    }

    @PostMapping("/bookings/{id}/check-out")
    @PreAuthorize(Roles.FRONT_DESK)
    BookingResponse checkOutById(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return BookingResponse.from(bookingService.checkOut(id, Roles.actorOf(jwt)));
    }

    /** FR-CHK-01: khách tự quét mã ở cửa. Công khai: mã QR 256 bit chính là bằng chứng sở hữu đơn. */
    @PostMapping("/kiosk/check-ins")
    KioskResponse kioskCheckIn(@Valid @RequestBody KioskRequest request) {
        return KioskResponse.from(bookingService.checkIn(request.qrToken(), request.branchId()));
    }

    @PostMapping("/kiosk/check-outs")
    KioskResponse kioskCheckOut(@Valid @RequestBody KioskRequest request) {
        return KioskResponse.from(bookingService.checkOut(request.qrToken(), request.branchId()));
    }
}
