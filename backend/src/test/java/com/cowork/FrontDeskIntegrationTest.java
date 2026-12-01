package com.cowork;

import com.cowork.support.ApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** van-hanh-quay.md, booking.md Prompt 3, tra-cuu-cho-trong.md Prompt 3: walk-in, đổi chỗ, màn hình vận hành, tự gán chỗ. Ngày riêng: 14/01/2027. */
class FrontDeskIntegrationTest extends ApiTest {

    private static final LocalDateTime DAY = LocalDateTime.of(2027, 1, 14, 7, 0);

    @Test
    void walkInIsPaidInCashAndCheckedInAtOnce() throws Exception {
        clock.set(DAY.withHour(9));
        Map<String, Object> request = new HashMap<>();
        request.put("booking", holdRequest("MR-01", "2027-01-14T09:00:00", "2027-01-14T10:00:00", "0984000001"));
        request.put("paymentMethod", "CASH");
        request.put("checkInNow", true);
        send(post("/api/walk-ins"), request, technicianAuth()).andExpect(status().isForbidden());
        JsonNode booking = body(send(post("/api/walk-ins"), request, receptionistAuth())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CHECKED_IN"))
                .andExpect(jsonPath("$.channel").value("WALK_IN")));
        send(post("/api/walk-ins"), request, receptionistAuth())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SLOT_UNAVAILABLE"));
        send(get("/api/bookings?code=" + booking.get("code").asText().toLowerCase()), null, receptionistAuth())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/ops/dashboard").param("branchId", String.valueOf(branchId())).header(AUTHORIZATION, receptionistAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resources[?(@.code == 'MR-01')].status").value(hasItem("OCCUPIED")))
                .andExpect(jsonPath("$.inUse[*].code").value(hasItem(booking.get("code").asText())))
                .andExpect(jsonPath("$.inUse[0].maskedPhone").value(org.hamcrest.Matchers.startsWith("*******")));
    }

    @Test
    void walkInThatCannotCheckInLeavesNothingBehind() throws Exception {
        clock.set(DAY);
        Map<String, Object> request = new HashMap<>();
        request.put("booking", holdRequest("MR-02", "2027-01-14T15:00:00", "2027-01-14T16:00:00", "0984000002"));
        request.put("paymentMethod", "CASH");
        request.put("checkInNow", true);
        send(post("/api/walk-ins"), request, receptionistAuth())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CHECK_IN_TOO_EARLY"));
        // Cả đơn rollback nên khung giờ vẫn trống
        hold("MR-02", "2027-01-14T15:00:00", "2027-01-14T16:00:00", "0984000003");
    }

    @Test
    void customerRequestedUpgradeChargesDifferenceButCenterFaultIsFree() throws Exception {
        clock.set(DAY);
        long paid = paidBooking("HD-01", "2027-01-14T09:00:00", "2027-01-14T11:00:00", "0984000004").get("id").asLong();
        send(post("/api/bookings/" + paid + "/swap"), Map.of("resourceId", resource("FD-01").getId(), "centerFault", false,
                "reason", "Khách muốn bàn rộng"), receptionistAuth())
                .andExpect(status().isOk())
                // 4 block × (35.000 − 25.000)
                .andExpect(jsonPath("$.outstandingAmount").value(40_000));
        long free = paidBooking("HD-02", "2027-01-14T09:00:00", "2027-01-14T11:00:00", "0984000005").get("id").asLong();
        send(post("/api/bookings/" + free + "/swap"), Map.of("resourceId", resource("FD-02").getId(), "centerFault", true,
                "reason", "Hỏng ổ cắm"), receptionistAuth())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outstandingAmount").value(0));
        send(post("/api/bookings/" + free + "/swap"), Map.of("resourceId", resource("FD-01").getId(), "centerFault", true,
                "reason", "x"), receptionistAuth())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SLOT_UNAVAILABLE"));
        send(get("/api/admin/audit-logs?action=BOOKING_SWAPPED&entityId=" + free), null, managerAuth())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].reason").value("Hỏng ổ cắm"));
    }

    @Test
    void crossSwapsDoNotDeadlock() throws Exception {
        clock.set(DAY);
        long a = paidBooking("HD-03", "2027-01-14T09:00:00", "2027-01-14T11:00:00", "0984000006").get("id").asLong();
        long b = paidBooking("HD-04", "2027-01-14T13:00:00", "2027-01-14T15:00:00", "0984000007").get("id").asLong();
        String auth = receptionistAuth();
        Long hd3 = resource("HD-03").getId();
        Long hd4 = resource("HD-04").getId();
        for (int round = 0; round < 5; round++) {
            boolean forward = round % 2 == 0;
            List<Integer> statuses = together(List.of(
                    () -> swapStatus(a, forward ? hd4 : hd3, auth),
                    () -> swapStatus(b, forward ? hd3 : hd4, auth)));
            assertThat(statuses).containsExactly(200, 200);
        }
    }

    @Test
    void simultaneousAutoAssignGivesEveryGuestADifferentDesk() throws Exception {
        clock.set(DAY);
        long branch = branchId();
        List<Callable<JsonNode>> calls = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Map<String, Object> request = Map.of("branchId", branch, "type", "HOT_DESK", "startAt", "2027-01-14T19:00:00",
                    "endAt", "2027-01-14T21:00:00", "partySize", 1,
                    "contact", Map.of("fullName", "Khách " + i, "phone", "098400010" + i));
            calls.add(() -> body(send(post("/api/bookings/auto-assign"), request, null).andExpect(status().isCreated())));
        }
        Set<Long> desks = new HashSet<>();
        for (JsonNode booking : together(calls)) {
            desks.add(booking.get("resourceId").asLong());
        }
        assertThat(desks).hasSize(6);
        send(post("/api/bookings/auto-assign"), Map.of("branchId", branch, "type", "HOT_DESK", "startAt", "2027-01-14T19:00:00",
                "endAt", "2027-01-14T21:00:00", "partySize", 1, "contact", Map.of("fullName", "Khách", "phone", "0984000200")), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_RESOURCE_AVAILABLE"));
        mvc.perform(get("/api/availability/suggestions").param("branchId", String.valueOf(branch)).param("type", "HOT_DESK")
                        .param("startAt", "2027-01-14T19:00:00").param("durationMinutes", "120"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nearbySlots[0].startAt").value("2027-01-14T17:00:00"))
                .andExpect(jsonPath("$.otherTypes[*].type").value(hasItem("FOCUS_BOOTH")));
    }

    private int swapStatus(long bookingId, Long resourceId, String auth) throws Exception {
        return send(post("/api/bookings/" + bookingId + "/swap"), Map.of("resourceId", resourceId, "centerFault", true, "reason", "đổi chéo"), auth)
                .andReturn().getResponse().getStatus();
    }

    private static <T> List<T> together(List<Callable<T>> calls) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        try {
            List<T> results = new ArrayList<>();
            for (Future<T> future : pool.invokeAll(calls, 30, TimeUnit.SECONDS)) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
