package com.cowork.presentation.controller;

import com.cowork.business.service.CompensationService;
import com.cowork.business.service.ServiceOrderService;
import com.cowork.business.service.TicketService;
import com.cowork.dataaccess.enums.CompensationStatus;
import com.cowork.dto.ServiceDtos.AssignTicketRequest;
import com.cowork.dto.ServiceDtos.CompensationRequest;
import com.cowork.dto.ServiceDtos.CompensationResponse;
import com.cowork.dto.ServiceDtos.CreateTicketRequest;
import com.cowork.dto.ServiceDtos.MenuEntry;
import com.cowork.dto.ServiceDtos.PlaceOrderRequest;
import com.cowork.dto.ServiceDtos.RejectRequest;
import com.cowork.dto.ServiceDtos.ServiceOrderResponse;
import com.cowork.dto.ServiceDtos.TicketResponse;
import com.cowork.dto.ServiceDtos.UpdateTicketRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/** UC10, UC11, UC17, UC18: gọi món, sự cố, đền bù. */
@RestController
@RequestMapping("/api")
class ServiceController {

    private final ServiceOrderService orders;
    private final TicketService tickets;
    private final CompensationService compensations;

    ServiceController(ServiceOrderService orders, TicketService tickets, CompensationService compensations) {
        this.orders = orders;
        this.tickets = tickets;
        this.compensations = compensations;
    }

    // ---------------- gọi món ----------------

    /** Thực đơn đang bán (công khai). */
    @GetMapping("/menu")
    List<MenuEntry> menu(@RequestParam Long branchId) {
        return orders.menu(branchId);
    }

    @PostMapping("/bookings/{bookingId}/service-orders")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.FRONT_DESK_OR_CUSTOMER)
    ServiceOrderResponse placeOrder(@PathVariable Long bookingId, @Valid @RequestBody PlaceOrderRequest request,
                                    @AuthenticationPrincipal Jwt jwt) {
        return orders.place(bookingId, request, Roles.actorOf(jwt));
    }

    @GetMapping("/bookings/{bookingId}/service-orders")
    @PreAuthorize(Roles.FRONT_DESK_OR_CUSTOMER)
    List<ServiceOrderResponse> ordersOf(@PathVariable Long bookingId, @AuthenticationPrincipal Jwt jwt) {
        return orders.listOf(bookingId, Roles.actorOf(jwt));
    }

    @GetMapping("/service-orders")
    @PreAuthorize(Roles.FRONT_DESK)
    List<ServiceOrderResponse> openOrders(@RequestParam Long branchId, @AuthenticationPrincipal Jwt jwt) {
        return orders.listOpen(branchId, Roles.actorOf(jwt));
    }

    @PostMapping("/service-orders/{id}/prepare")
    @PreAuthorize(Roles.FRONT_DESK)
    ServiceOrderResponse prepare(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return orders.prepare(id, Roles.actorOf(jwt));
    }

    @PostMapping("/service-orders/{id}/deliver")
    @PreAuthorize(Roles.FRONT_DESK)
    ServiceOrderResponse deliver(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return orders.deliver(id, Roles.actorOf(jwt));
    }

    @PostMapping("/service-orders/{id}/reject")
    @PreAuthorize(Roles.FRONT_DESK)
    ServiceOrderResponse reject(@PathVariable Long id, @Valid @RequestBody RejectRequest request, @AuthenticationPrincipal Jwt jwt) {
        return orders.reject(id, request.reason(), Roles.actorOf(jwt));
    }

    // ---------------- ticket ----------------

    @PostMapping("/tickets")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.ANYONE_SIGNED_IN)
    TicketResponse createTicket(@Valid @RequestBody CreateTicketRequest request, @AuthenticationPrincipal Jwt jwt) {
        return tickets.create(request, Roles.actorOf(jwt));
    }

    @PostMapping(value = "/tickets/{id}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(Roles.ANYONE_SIGNED_IN)
    TicketResponse attach(@PathVariable Long id, @RequestPart("file") MultipartFile file, @AuthenticationPrincipal Jwt jwt)
            throws IOException {
        return tickets.attach(id, file.getBytes(), Roles.actorOf(jwt));
    }

    @GetMapping("/tickets/{id}")
    @PreAuthorize(Roles.ANYONE_SIGNED_IN)
    TicketResponse ticket(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return tickets.get(id, Roles.actorOf(jwt));
    }

    @GetMapping("/me/tickets")
    @PreAuthorize(Roles.CUSTOMER_OR_GUEST)
    List<TicketResponse> myTickets(@AuthenticationPrincipal Jwt jwt) {
        return tickets.listMine(Roles.actorOf(jwt));
    }

    @GetMapping("/tickets")
    @PreAuthorize(Roles.ALL_STAFF)
    List<TicketResponse> tickets(@RequestParam Long branchId, @RequestParam(defaultValue = "true") boolean openOnly,
                                 @AuthenticationPrincipal Jwt jwt) {
        return tickets.list(branchId, openOnly, Roles.actorOf(jwt));
    }

    @PostMapping("/tickets/{id}/assign")
    @PreAuthorize(Roles.ALL_STAFF)
    TicketResponse assign(@PathVariable Long id, @Valid @RequestBody AssignTicketRequest request, @AuthenticationPrincipal Jwt jwt) {
        return tickets.assign(id, request.staffId(), Roles.actorOf(jwt));
    }

    @PutMapping("/tickets/{id}")
    @PreAuthorize(Roles.ALL_STAFF)
    TicketResponse updateTicket(@PathVariable Long id, @Valid @RequestBody UpdateTicketRequest request, @AuthenticationPrincipal Jwt jwt) {
        return tickets.update(id, request, Roles.actorOf(jwt));
    }

    // ---------------- đền bù ----------------

    @PostMapping("/compensations")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.FRONT_DESK)
    CompensationResponse compensate(@Valid @RequestBody CompensationRequest request, @AuthenticationPrincipal Jwt jwt) {
        return compensations.propose(request, Roles.actorOf(jwt));
    }

    @GetMapping("/compensations")
    @PreAuthorize(Roles.FRONT_DESK)
    List<CompensationResponse> compensations(@RequestParam Long branchId, @RequestParam(required = false) CompensationStatus status,
                                             @AuthenticationPrincipal Jwt jwt) {
        return compensations.list(branchId, status, Roles.actorOf(jwt));
    }

    @PostMapping("/compensations/{id}/approve")
    @PreAuthorize(Roles.ADMIN_MANAGER)
    CompensationResponse approve(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return compensations.approve(id, Roles.actorOf(jwt));
    }

    @PostMapping("/compensations/{id}/reject")
    @PreAuthorize(Roles.ADMIN_MANAGER)
    CompensationResponse rejectCompensation(@PathVariable Long id, @Valid @RequestBody RejectRequest request,
                                            @AuthenticationPrincipal Jwt jwt) {
        return compensations.reject(id, request.reason(), Roles.actorOf(jwt));
    }
}
