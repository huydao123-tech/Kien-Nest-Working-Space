package com.cowork.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Hàm phụ gọi API cho các integration test đi qua nhiều bước (giữ chỗ, trả tiền, check-in...). */
public abstract class ApiTest extends IntegrationTest {

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected ObjectMapper json;

    /** Gửi JSON kèm token ({@code auth} rỗng = không đăng nhập). */
    protected ResultActions send(MockHttpServletRequestBuilder request, Object body, String auth) throws Exception {
        request.contentType(MediaType.APPLICATION_JSON);
        if (body != null) {
            request.content(json.writeValueAsString(body));
        }
        if (auth != null) {
            request.header(AUTHORIZATION, auth);
        }
        return mvc.perform(request);
    }

    protected JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    protected Map<String, Object> holdRequest(String resourceCode, String startAt, String endAt, String phone) {
        Map<String, Object> request = new HashMap<>();
        request.put("resourceId", resource(resourceCode).getId());
        request.put("startAt", startAt);
        request.put("endAt", endAt);
        request.put("partySize", 1);
        request.put("contact", Map.of("fullName", "Khách " + phone, "phone", phone));
        return request;
    }

    protected JsonNode hold(String resourceCode, String startAt, String endAt, String phone) throws Exception {
        return body(send(post("/api/bookings"), holdRequest(resourceCode, startAt, endAt, phone), null).andExpect(status().isCreated()));
    }

    /** Mở giao dịch online, trả về mã giao dịch của cổng. */
    protected JsonNode pay(long bookingId) throws Exception {
        return body(send(post("/api/bookings/" + bookingId + "/payments"), Map.of("method", "VIETQR"), null).andExpect(status().isCreated()));
    }

    protected ResultActions settleAtGateway(JsonNode payment, boolean webhook) throws Exception {
        return mvc.perform(post("/api/payments/sandbox/" + payment.get("gatewayTransactionId").asText() + "/complete")
                .param("amount", payment.get("amount").asText()).param("webhook", String.valueOf(webhook)));
    }

    protected JsonNode paidBooking(String resourceCode, String startAt, String endAt, String phone) throws Exception {
        JsonNode booking = hold(resourceCode, startAt, endAt, phone);
        settleAtGateway(pay(booking.get("id").asLong()), true).andExpect(status().isOk());
        return booking;
    }

    protected JsonNode booking(long id) throws Exception {
        return body(send(get("/api/bookings/" + id), null, adminAuth()).andExpect(status().isOk()));
    }

    /** Token khách vãng lai của đơn. */
    protected String guestAuth(JsonNode booking, String phone) throws Exception {
        return "Bearer " + body(send(post("/api/auth/guest"), Map.of("code", booking.get("code").asText(), "phone", phone), null)
                .andExpect(status().isOk())).get("accessToken").asText();
    }

    protected long branchId() throws Exception {
        for (JsonNode branch : body(mvc.perform(get("/api/branches")))) {
            if ("HCM-Q1".equals(branch.get("code").asText())) {
                return branch.get("id").asLong();
            }
        }
        throw new IllegalStateException("Không có chi nhánh HCM-Q1");
    }

    /** Khách đăng ký bằng email, trả về header Authorization. */
    protected String customerAuth(String email, String phone) throws Exception {
        return "Bearer " + body(send(post("/api/auth/register/email"), Map.of("email", email, "phone", phone, "fullName", "Khách " + phone,
                "password", "Matkhau@1"), null).andExpect(status().isCreated())).get("accessToken").asText();
    }
}
