package com.cowork.presentation.controller;

import com.cowork.business.service.ResourceService;
import com.cowork.dataaccess.entity.SpaceResource;
import com.cowork.dataaccess.enums.ResourceStatus;
import com.cowork.dataaccess.enums.ResourceTypeCode;
import com.cowork.dto.BookingDtos.BookingSummary;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/resources")
class ResourceController {

    private final ResourceService resourceService;

    ResourceController(ResourceService resourceService) {
        this.resourceService = resourceService;
    }

    @GetMapping
    @PreAuthorize(Roles.ALL_STAFF)
    List<ResourceResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return resourceService.list(Roles.actorOf(jwt)).stream().map(ResourceResponse::from).toList();
    }

    @PostMapping("/{id}/maintenance")
    @PreAuthorize(Roles.MAINTENANCE)
    ResourceResponse markMaintenance(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return ResourceResponse.from(resourceService.markMaintenance(id, Roles.actorOf(jwt)));
    }

    @PostMapping("/{id}/reactivate")
    @PreAuthorize(Roles.MAINTENANCE)
    ResourceResponse reactivate(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return ResourceResponse.from(resourceService.reactivate(id, Roles.actorOf(jwt)));
    }

    /** FR-CHK-08: đã dọn xong. */
    @PostMapping("/{id}/cleaned")
    @PreAuthorize(Roles.ALL_STAFF)
    ResourceResponse cleaned(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return ResourceResponse.from(resourceService.markCleaned(id, Roles.actorOf(jwt)));
    }

    /** FR-OPS-07: đơn đã thanh toán bị ảnh hưởng khi vị trí bảo trì. */
    @GetMapping("/{id}/affected-bookings")
    @PreAuthorize(Roles.ALL_STAFF)
    List<BookingSummary> affectedBookings(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return resourceService.affectedBookings(id, Roles.actorOf(jwt));
    }

    record ResourceResponse(Long id, String code, String name, ResourceTypeCode type, int capacity, ResourceStatus status,
                            boolean needsCleaning) {

        static ResourceResponse from(SpaceResource r) {
            return new ResourceResponse(r.getId(), r.getCode(), r.getName(), r.getType(), r.getCapacity(), r.getStatus(), r.isNeedsCleaning());
        }
    }
}
