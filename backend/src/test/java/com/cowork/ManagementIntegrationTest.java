package com.cowork;

import com.cowork.business.service.SettingService;
import com.cowork.config.BookingProperties;
import com.cowork.support.ApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** quan-tri.md, bao-cao.md, membership.md Prompt 2, authentication.md Prompt 3. Ngày riêng: 18/01–20/01/2027. */
class ManagementIntegrationTest extends ApiTest {

    private static final LocalDateTime DAY = LocalDateTime.of(2027, 1, 18, 7, 0);

    @Autowired
    BookingProperties properties;

    @Autowired
    SettingService settings;

    @Test
    void maintenanceWindowBlocksBookingOnlyInsideTheWindow() throws Exception {
        clock.set(DAY);
        Long desk = resource("HD-01").getId();
        JsonNode window = body(send(post("/api/admin/maintenance-windows"), Map.of("resourceId", desk, "startAt", "2027-01-18T09:00:00",
                "endAt", "2027-01-18T11:00:00", "reason", "Thay ghế"), technicianAuth()).andExpect(status().isCreated()));
        send(post("/api/bookings"), holdRequest("HD-01", "2027-01-18T10:00:00", "2027-01-18T12:00:00", "0985000001"), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESOURCE_UNDER_MAINTENANCE"));
        hold("HD-01", "2027-01-18T11:00:00", "2027-01-18T13:00:00", "0985000001");
        mvc.perform(get("/api/availability").param("branchId", String.valueOf(branchId())).param("type", "HOT_DESK")
                        .param("startAt", "2027-01-18T09:00:00").param("durationMinutes", "60"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.code == 'HD-01')]").isEmpty());
        send(delete("/api/admin/maintenance-windows/" + window.get("id").asLong()), null, technicianAuth()).andExpect(status().isNoContent());
        hold("HD-01", "2027-01-18T09:00:00", "2027-01-18T11:00:00", "0985000002");
    }

    @Test
    void holidayUsesWeekendPriceUntilHolidayPriceIsSet() throws Exception {
        clock.set(DAY);
        JsonNode holiday = body(send(post("/api/admin/holidays"), Map.of("date", "2027-01-19", "name", "Lễ thử"), managerAuth())
                .andExpect(status().isCreated()));
        send(post("/api/admin/holidays"), Map.of("date", "2027-01-19", "name", "Trùng"), managerAuth())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("HOLIDAY_ALREADY_EXISTS"));
        price("2027-01-19T09:00:00").andExpect(jsonPath("$[0].quote.total.amount").value(36_000));

        Map<String, Object> rule = new HashMap<>(Map.of("type", "HOT_DESK", "dayType", "HOLIDAY", "startMinute", 0, "endMinute", 1440,
                "pricePerBlock", 40_000, "label", "Ngày lễ", "effectiveFrom", "2027-01-19", "effectiveTo", "2027-01-19"));
        long ruleId = body(send(post("/api/admin/price-rules"), rule, managerAuth()).andExpect(status().isCreated())).get("id").asLong();
        send(post("/api/admin/price-rules"), rule, managerAuth())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRICE_RULE_OVERLAP"));
        // Khác ngày hiệu lực thì không chồng nhau
        rule.put("effectiveFrom", "2027-01-20");
        rule.put("effectiveTo", "2027-01-20");
        long laterId = body(send(post("/api/admin/price-rules"), rule, managerAuth()).andExpect(status().isCreated())).get("id").asLong();
        price("2027-01-19T09:00:00").andExpect(jsonPath("$[0].quote.total.amount").value(80_000));

        for (long id : new long[]{ruleId, laterId}) {
            send(delete("/api/admin/price-rules/" + id), null, managerAuth()).andExpect(status().isNoContent());
        }
        send(delete("/api/admin/holidays/" + holiday.get("id").asLong()), null, managerAuth()).andExpect(status().isNoContent());
        price("2027-01-19T09:00:00").andExpect(jsonPath("$[0].quote.total.amount").value(50_000));
    }

    @Test
    void adminChangesHoldDurationWithoutRestart() throws Exception {
        clock.set(DAY);
        String path = "/api/admin/settings/booking.hold-duration";
        try {
            send(put(path), Map.of("value", "5"), managerAuth()).andExpect(status().isForbidden());
            send(put(path), Map.of("value", "11"), adminAuth())
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value("INVALID_SETTING"));
            send(put(path), Map.of("value", "abc"), adminAuth()).andExpect(status().isUnprocessableEntity());
            send(put("/api/admin/settings/unknown"), Map.of("value", "5"), adminAuth()).andExpect(status().isNotFound());
            send(put(path), Map.of("value", "5"), adminAuth())
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.overridden").value(true));
            assertThat(properties.holdDuration().toMinutes()).isEqualTo(5);
            JsonNode booking = hold("HD-02", "2027-01-18T09:00:00", "2027-01-18T11:00:00", "0985000003");
            assertThat(booking.get("holdExpiresAt").asText()).isEqualTo("2027-01-18T07:05:00");
        } finally {
            send(put(path), Map.of("value", "10"), adminAuth()).andExpect(status().isOk());
        }
        settings.refresh();
        assertThat(properties.holdDuration().toMinutes()).isEqualTo(10);
    }

    @Test
    void customerBuysMembershipAndItActivatesOnlyAfterPayment() throws Exception {
        clock.set(DAY);
        String customer = customerAuth("goi.khach@example.com", "0985000010");
        long plan = body(mvc.perform(get("/api/membership-plans")).andExpect(status().isOk())).get(0).get("id").asLong();
        JsonNode payment = body(send(post("/api/me/memberships"), Map.of("planId", plan, "method", "VIETQR"), customer)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value(900_000)));
        send(get("/api/auth/me"), null, customer).andExpect(jsonPath("$.membership.remainingMinutes").value(0));
        send(post("/api/me/memberships/" + payment.get("membershipPassId").asLong() + "/payments"), Map.of("method", "VIETQR"), customer)
                .andExpect(jsonPath("$.paymentId").value(payment.get("paymentId").asLong()));
        clock.set(DAY.plusDays(1));
        settleAtGateway(payment, true).andExpect(status().isOk());
        settleAtGateway(payment, true).andExpect(status().isOk());
        // Token cũ đã hết 8 giờ nên đăng nhập lại
        customer = "Bearer " + body(send(post("/api/auth/login"), Map.of("login", "0985000010", "password", "Matkhau@1"), null))
                .get("accessToken").asText();
        send(get("/api/auth/me"), null, customer)
                .andExpect(jsonPath("$.membership.remainingMinutes").value(1200))
                .andExpect(jsonPath("$.membership.passes[0].expiresAt").value("2027-02-18T07:00:00"));

        String other = customerAuth("goi.quay@example.com", "0985000011");
        long customerId = body(send(get("/api/auth/me"), null, other)).get("id").asLong();
        send(post("/api/customers/" + customerId + "/memberships"), Map.of("planId", plan, "method", "CASH"), receptionistAuth())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.remainingMinutes").value(1200));
    }

    @Test
    void changingPasswordRevokesOldToken() throws Exception {
        clock.set(DAY);
        String old = customerAuth("token.khach@example.com", "0985000012");
        clock.set(DAY.plusMinutes(1));
        send(post("/api/auth/me/password"), Map.of("currentPassword", "Matkhau@1", "newPassword", "Matkhau@2"), old)
                .andExpect(status().isNoContent());
        send(get("/api/auth/me"), null, old).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        String fresh = "Bearer " + body(send(post("/api/auth/login"), Map.of("login", "0985000012", "password", "Matkhau@2"), null))
                .get("accessToken").asText();
        send(get("/api/auth/me"), null, fresh).andExpect(status().isOk());
    }

    @Test
    void lockedStaffAndOtherBranchStaffAreRejected() throws Exception {
        clock.set(DAY);
        long branch = body(send(post("/api/admin/branches"), Map.of("code", "TEST-B2", "name", "Chi nhánh 2", "address", "Số 2",
                "openTime", "08:00:00", "closeTime", "20:00:00"), adminAuth()).andExpect(status().isCreated())).get("id").asLong();
        Map<String, Object> staff = new HashMap<>(Map.of("fullName", "Lễ tân 2", "email", "letan2@cowork.example", "password", DEMO_PASSWORD,
                "role", "RECEPTIONIST", "branchId", branch, "compensationLimit", 0));
        long staffId = body(send(post("/api/admin/staff"), staff, adminAuth()).andExpect(status().isCreated())).get("id").asLong();
        String auth = staffAuth("letan2@cowork.example");
        long booking = paidBooking("HD-03", "2027-01-18T09:00:00", "2027-01-18T11:00:00", "0985000013").get("id").asLong();

        send(get("/api/bookings/" + booking), null, auth).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("BRANCH_FORBIDDEN"));
        send(get("/api/bookings?phone=0985000013"), null, auth).andExpect(jsonPath("$.totalElements").value(0));
        send(get("/api/ops/dashboard?branchId=" + branchId()), null, auth).andExpect(status().isForbidden());

        clock.set(DAY.plusMinutes(1));
        staff.remove("password");
        staff.put("status", "LOCKED");
        send(put("/api/admin/staff/" + staffId), staff, adminAuth()).andExpect(status().isOk());
        send(get("/api/bookings"), null, auth).andExpect(status().isUnauthorized());
        send(delete("/api/admin/staff/" + staffId), null, adminAuth()).andExpect(status().isNoContent());
        send(delete("/api/admin/branches/" + branch), null, adminAuth()).andExpect(status().isNoContent());
    }

    @Test
    void reportsCoverOccupancyRevenueOperationsAndExport() throws Exception {
        clock.set(DAY.plusDays(2));
        long used = paidBooking("EV-01", "2027-01-20T09:00:00", "2027-01-20T11:00:00", "0985000020").get("id").asLong();
        paidBooking("EV-01", "2027-01-20T13:00:00", "2027-01-20T15:00:00", "0985000021");
        clock.set(DAY.plusDays(2).withHour(9));
        send(post("/api/bookings/" + used + "/check-in"), null, receptionistAuth()).andExpect(status().isOk());
        clock.set(DAY.plusDays(2).withHour(11));
        send(post("/api/bookings/" + used + "/check-out"), null, receptionistAuth()).andExpect(status().isOk());

        report("occupancy", "&type=EVENT_SPACE")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usedMinutes").value(120))
                // 1 vị trí × 15 giờ mở cửa
                .andExpect(jsonPath("$.availableMinutes").value(900))
                .andExpect(jsonPath("$.heatmap[?(@.dayOfWeek == 3 && @.hour == 9)].usedMinutes").value(60));
        report("revenue", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.gross").value(4_000_000))
                .andExpect(jsonPath("$.collected").value(4_000_000));
        report("operations", "").andExpect(status().isOk()).andExpect(jsonPath("$.bookings").value(2));
        report("promotions", "").andExpect(status().isOk());
        mvc.perform(get("/api/reports/revenue?branchId=" + branchId() + "&from=2027-01-20&to=2027-01-19").header(AUTHORIZATION, managerAuth()))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/reports/revenue?branchId=" + branchId() + "&from=2026-01-20&to=2027-01-19").header(AUTHORIZATION, managerAuth()))
                .andExpect(jsonPath("$.code").value("REPORT_RANGE_TOO_LONG"));
        mvc.perform(get("/api/reports/revenue?branchId=" + branchId() + "&from=2027-01-20&to=2027-01-20").header(AUTHORIZATION, receptionistAuth()))
                .andExpect(status().isForbidden());

        byte[] xlsx = report("export", "").andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        StringBuilder names = new StringBuilder();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(xlsx), StandardCharsets.UTF_8)) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                names.append(entry.getName()).append(' ');
            }
        }
        assertThat(names.toString()).contains("xl/workbook.xml", "xl/worksheets/sheet4.xml", "[Content_Types].xml");
    }

    private ResultActions report(String name, String extra) throws Exception {
        return mvc.perform(get("/api/reports/" + name + "?branchId=" + branchId() + "&from=2027-01-20&to=2027-01-20" + extra)
                .header(AUTHORIZATION, managerAuth()));
    }

    private ResultActions price(String startAt) throws Exception {
        return mvc.perform(get("/api/availability").param("branchId", String.valueOf(branchId())).param("type", "HOT_DESK")
                .param("startAt", startAt).param("durationMinutes", "60")).andExpect(status().isOk());
    }
}
