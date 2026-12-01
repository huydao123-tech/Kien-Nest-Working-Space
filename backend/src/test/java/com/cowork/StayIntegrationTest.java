package com.cowork;

import com.cowork.support.ApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** check-in-out.md, dich-vu-tai-cho.md: kiosk, Wi-Fi, gia hạn, trả online, gọi món, sự cố, đền bù. Ngày riêng: 13/01/2027. */
class StayIntegrationTest extends ApiTest {

    private static final LocalDateTime DAY = LocalDateTime.of(2027, 1, 13, 7, 0);

    @Test
    void guestChecksInAtKioskExtendsPaysOnlineAndLeaves() throws Exception {
        clock.set(DAY);
        JsonNode booking = paidBooking("HD-01", "2027-01-13T09:00:00", "2027-01-13T11:00:00", "0983000001");
        long id = booking.get("id").asLong();
        String qr = booking.get("qrToken").asText();
        String guest = guestAuth(booking, "0983000001");

        clock.set(DAY.withHour(8).withMinute(50));
        send(post("/api/kiosk/check-ins"), Map.of("qrToken", qr, "branchId", 999_999), null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("WRONG_BRANCH"));
        send(post("/api/kiosk/check-ins"), Map.of("qrToken", qr, "branchId", branchId()), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CHECKED_IN"));
        send(get("/api/bookings/" + id + "/wifi"), null, guest)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(booking.get("code").asText().toLowerCase()));

        // Gia hạn: xem giá trước, rồi mới gia hạn
        clock.set(DAY.withHour(10).withMinute(30));
        mvc.perform(get("/api/bookings/" + id + "/extension-quote").param("newEndAt", "2027-01-13T12:00:00").header(AUTHORIZATION, guest))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(50_000))
                .andExpect(jsonPath("$.available").value(true));
        send(post("/api/bookings/" + id + "/extend"), Map.of("newEndAt", "2027-01-13T12:00:00"), guest)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outstandingAmount").value(50_000));

        // Trả khoản phát sinh online
        settleAtGateway(pay(id), true).andExpect(status().isOk());
        assertThat(booking(id).get("outstandingAmount").asLong()).isZero();

        clock.set(DAY.withHour(11).withMinute(55));
        send(post("/api/kiosk/check-outs"), Map.of("qrToken", qr, "branchId", branchId()), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        assertThat(resource("HD-01").isNeedsCleaning()).isTrue();
        send(get("/api/bookings/" + id + "/wifi"), null, guest).andExpect(status().isOk()).andExpect(jsonPath("$").doesNotExist());
        send(post("/api/resources/" + resource("HD-01").getId() + "/cleaned"), null, receptionistAuth()).andExpect(status().isOk());
        assertThat(resource("HD-01").isNeedsCleaning()).isFalse();
    }

    @Test
    void guestTokenOnlyOpensItsOwnBooking() throws Exception {
        clock.set(DAY);
        JsonNode mine = paidBooking("HD-02", "2027-01-13T09:00:00", "2027-01-13T11:00:00", "0983000002");
        JsonNode other = paidBooking("HD-03", "2027-01-13T09:00:00", "2027-01-13T11:00:00", "0983000003");
        String guest = guestAuth(mine, "0983000002");

        send(get("/api/bookings/" + mine.get("id").asLong()), null, guest).andExpect(status().isOk());
        send(get("/api/bookings/" + other.get("id").asLong()), null, guest).andExpect(status().isNotFound());
        send(get("/api/bookings"), null, guest).andExpect(status().isForbidden());
        send(post("/api/auth/guest"), Map.of("code", mine.get("code").asText(), "phone", "0983000003"), null)
                .andExpect(status().isNotFound());
    }

    @Test
    void nextGuestWaitsUntilPreviousOneLeaves() throws Exception {
        clock.set(DAY);
        long first = paidBooking("HD-04", "2027-01-13T09:00:00", "2027-01-13T11:00:00", "0983000004").get("id").asLong();
        long second = paidBooking("HD-04", "2027-01-13T11:00:00", "2027-01-13T13:00:00", "0983000005").get("id").asLong();
        clock.set(DAY.withHour(9));
        send(post("/api/bookings/" + first + "/check-in"), null, receptionistAuth()).andExpect(status().isOk());
        clock.set(DAY.withHour(10).withMinute(50));
        send(post("/api/bookings/" + second + "/check-in"), null, receptionistAuth())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESOURCE_STILL_OCCUPIED"));
        send(post("/api/bookings/" + first + "/check-out"), null, receptionistAuth()).andExpect(status().isOk());
        send(post("/api/bookings/" + second + "/check-in"), null, receptionistAuth()).andExpect(status().isOk());
    }

    @Test
    void firstDrinkIsFreeAndDeliveredItemsAreCharged() throws Exception {
        clock.set(DAY);
        JsonNode booking = paidBooking("FD-01", "2027-01-13T09:00:00", "2027-01-13T11:00:00", "0983000006");
        long id = booking.get("id").asLong();
        String guest = guestAuth(booking, "0983000006");
        long coffee = menuItem("Cà phê sữa đá");
        Map<String, Object> twoCoffees = Map.of("items", List.of(Map.of("menuItemId", coffee, "quantity", 2)));
        send(post("/api/bookings/" + id + "/service-orders"), twoCoffees, guest)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_BOOKING_STATE"));

        clock.set(DAY.withHour(9));
        send(post("/api/bookings/" + id + "/check-in"), null, receptionistAuth()).andExpect(status().isOk());
        JsonNode order = body(send(post("/api/bookings/" + id + "/service-orders"), twoCoffees, guest)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.total").value(29_000)));
        // Cốc miễn phí đã dùng ở đơn trên
        JsonNode second = body(send(post("/api/bookings/" + id + "/service-orders"), twoCoffees, guest)
                .andExpect(jsonPath("$.total").value(58_000)));
        long orderId = order.get("id").asLong();
        send(post("/api/service-orders/" + orderId + "/prepare"), null, receptionistAuth()).andExpect(status().isOk());
        send(post("/api/service-orders/" + orderId + "/deliver"), null, receptionistAuth()).andExpect(status().isOk());
        send(post("/api/service-orders/" + orderId + "/deliver"), null, receptionistAuth())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_ORDER_STATE"));
        send(post("/api/service-orders/" + second.get("id").asLong() + "/reject"), Map.of("reason", "Hết cà phê"), receptionistAuth())
                .andExpect(status().isOk());
        assertThat(booking(id).get("outstandingAmount").asLong()).isEqualTo(29_000);

        // Còn nợ nên check-out xong phải thu tiền mới hoàn tất
        clock.set(DAY.withHour(10));
        send(post("/api/bookings/" + id + "/check-out"), null, receptionistAuth())
                .andExpect(jsonPath("$.status").value("CHECKED_OUT"));
        send(post("/api/bookings/" + id + "/settle"), Map.of("amount", 29_000, "method", "POS"), receptionistAuth())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void networkTicketIsHighPriorityAndCustomerFollowsIt() throws Exception {
        clock.set(DAY);
        JsonNode booking = paidBooking("FD-02", "2027-01-13T09:00:00", "2027-01-13T11:00:00", "0983000007");
        String guest = guestAuth(booking, "0983000007");
        JsonNode ticket = body(send(post("/api/tickets"), Map.of("bookingId", booking.get("id").asLong(), "category", "NETWORK",
                "description", "Mất mạng"), guest)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.priority").value("HIGH")));
        String path = "/api/tickets/" + ticket.get("id").asLong();
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 0, 0, 0};
        mvc.perform(multipart(path + "/attachments").file(new MockMultipartFile("file", "a.png", "image/png", png)).header(AUTHORIZATION, guest))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attachments.length()").value(1));
        mvc.perform(multipart(path + "/attachments").file(new MockMultipartFile("file", "a.png", "image/png", "<script>".getBytes()))
                        .header(AUTHORIZATION, guest))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_IMAGE"));

        send(put(path), Map.of("status", "CLOSED"), guest).andExpect(status().isForbidden());
        send(put(path), Map.of("status", "RESOLVED"), technicianAuth())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("RESOLUTION_REQUIRED"));
        send(put(path), Map.of("status", "RESOLVED", "resolution", "Đã thay cáp"), technicianAuth()).andExpect(status().isOk());
        send(put(path), Map.of("status", "ON_HOLD"), technicianAuth())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_TICKET_STATE"));
        send(get("/api/me/tickets"), null, guest)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("RESOLVED"))
                .andExpect(jsonPath("$[0].resolution").value("Đã thay cáp"));
    }

    @Test
    void compensationAboveLimitNeedsManagerApproval() throws Exception {
        clock.set(DAY);
        JsonNode booking = paidBooking("FD-03", "2027-01-13T09:00:00", "2027-01-13T11:00:00", "0983000008");
        long id = booking.get("id").asLong();
        // Hạn mức của lễ tân mẫu: 100.000đ
        send(post("/api/compensations"), Map.of("bookingId", id, "type", "VOUCHER", "value", 100_000, "reason", "Mất điện"), receptionistAuth())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.voucherCode").isNotEmpty());
        JsonNode pending = body(send(post("/api/compensations"), Map.of("bookingId", id, "type", "VOUCHER", "value", 100_001,
                "reason", "Mất điện lâu"), receptionistAuth())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.voucherCode").doesNotExist()));
        String path = "/api/compensations/" + pending.get("id").asLong();
        send(post(path + "/approve"), null, receptionistAuth()).andExpect(status().isForbidden());
        send(post(path + "/approve"), null, managerAuth()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
        send(post(path + "/approve"), null, managerAuth())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_COMPENSATION_STATE"));
        send(post("/api/compensations"), Map.of("bookingId", id, "type", "REFUND", "value", 9_000_000, "reason", "x"), managerAuth())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("COMPENSATION_TOO_LARGE"));
        send(get("/api/admin/audit-logs?action=COMPENSATION_APPROVED"), null, managerAuth())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].entityType").value("compensation"));
    }

    private long menuItem(String name) throws Exception {
        for (JsonNode item : body(mvc.perform(get("/api/menu").param("branchId", String.valueOf(branchId()))))) {
            if (item.get("name").asText().equals(name)) {
                return item.get("id").asLong();
            }
        }
        throw new IllegalStateException(name);
    }
}
