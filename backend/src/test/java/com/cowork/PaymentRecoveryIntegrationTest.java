package com.cowork;

import com.cowork.business.service.BookingService;
import com.cowork.business.service.PaymentService;
import com.cowork.business.service.RefundProcessingService;
import com.cowork.business.service.RefundService;
import com.cowork.dataaccess.entity.Refund;
import com.cowork.dataaccess.enums.RefundStatus;
import com.cowork.dataaccess.repository.PaymentRepository;
import com.cowork.dataaccess.repository.RefundRepository;
import com.cowork.support.ApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** thanh-toan.md: đối soát, hoàn tiền tự động, tiền về trễ, thu tại quầy, biên lai. Ngày riêng: 12/01/2027 (HD-01..HD-06). */
class PaymentRecoveryIntegrationTest extends ApiTest {

    private static final LocalDateTime DAY = LocalDateTime.of(2027, 1, 12, 7, 0);

    @Autowired
    PaymentService payments;

    @Autowired
    PaymentRepository paymentRepository;

    @Autowired
    RefundService refunds;

    @Autowired
    RefundProcessingService refundProcessing;

    @Autowired
    RefundRepository refundRepository;

    @Autowired
    BookingService bookingService;

    @Test
    void reconciliationConfirmsBookingWhenWebhookIsLost() throws Exception {
        clock.set(DAY);
        JsonNode booking = hold("HD-01", "2027-01-12T15:00:00", "2027-01-12T17:00:00", "0982000001");
        long id = booking.get("id").asLong();
        JsonNode payment = pay(id);
        settleAtGateway(payment, false).andExpect(status().isOk());
        assertThat(booking(id).get("status").asText()).isEqualTo("HELD");

        clock.set(DAY.plusMinutes(3));
        long paymentId = payment.get("paymentId").asLong();
        assertThat(payments.findUnsettledIds()).contains(paymentId);
        payments.reconcile(paymentId);
        payments.reconcile(paymentId);

        assertThat(booking(id).get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(booking(id).get("paidAmount").asLong()).isEqualTo(100_000);
        assertThat(payments.findUnsettledIds()).doesNotContain(paymentId);
    }

    @Test
    void cancelledBookingIsRefundedThroughGatewayExactlyOnce() throws Exception {
        clock.set(DAY);
        long id = paidBooking("HD-02", "2027-01-12T13:00:00", "2027-01-12T15:00:00", "0982000002").get("id").asLong();
        send(post("/api/bookings/" + id + "/cancel"), null, receptionistAuth()).andExpect(status().isOk());
        Long refundId = refundsOf(id).get(0).getId();
        assertThat(refunds.findProcessableIds()).contains(refundId);

        refundProcessing.process(refundId);
        refundProcessing.process(refundId);

        Refund refund = refundRepository.findById(refundId).orElseThrow();
        assertThat(refund.getStatus()).isEqualTo(RefundStatus.REFUNDED);
        assertThat(refund.getAttempts()).isEqualTo(1);
        assertThat(refund.getGatewayRefundId()).startsWith("SBX-RF-");
        send(post("/api/refunds/" + refundId + "/complete"), null, managerAuth())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_REFUND_STATE"));
    }

    @Test
    void latePaymentLetsCustomerPickEquivalentSeatInsteadOfRefund() throws Exception {
        clock.set(DAY);
        JsonNode booking = hold("HD-03", "2027-01-12T09:00:00", "2027-01-12T11:00:00", "0982000003");
        long id = booking.get("id").asLong();
        JsonNode payment = pay(id);
        clock.set(DAY.plusMinutes(11));
        bookingService.expireHold(id);
        paidBooking("HD-03", "2027-01-12T09:00:00", "2027-01-12T11:00:00", "0982000004");

        settleAtGateway(payment, true).andExpect(status().isOk());
        assertThat(booking(id).get("status").asText()).isEqualTo("REFUND_PENDING");
        Long refundId = refundsOf(id).get(0).getId();
        // Trong thời gian khách chọn chỗ thì chưa hoàn
        refundProcessing.process(refundId);
        assertThat(refundRepository.findById(refundId).orElseThrow().getStatus()).isEqualTo(RefundStatus.REQUESTED);

        String guest = guestAuth(booking, "0982000003");
        JsonNode alternatives = body(send(get("/api/bookings/" + id + "/alternatives"), null, guest).andExpect(status().isOk()));
        assertThat(alternatives).isNotEmpty();
        send(post("/api/bookings/" + id + "/relocate"), Map.of("resourceId", resource("MR-01").getId()), guest)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("RELOCATE_NOT_ALLOWED"));
        send(post("/api/bookings/" + id + "/relocate"), Map.of("resourceId", alternatives.get(0).get("resourceId").asLong()), guest)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        assertThat(refundRepository.findById(refundId).orElseThrow().getStatus()).isEqualTo(RefundStatus.CANCELLED);
    }

    @Test
    void latePaymentIsRefundedWhenCustomerDoesNotChoose() throws Exception {
        clock.set(DAY);
        JsonNode booking = hold("HD-04", "2027-01-12T09:00:00", "2027-01-12T11:00:00", "0982000005");
        long id = booking.get("id").asLong();
        JsonNode payment = pay(id);
        clock.set(DAY.plusMinutes(11));
        bookingService.expireHold(id);
        paidBooking("HD-04", "2027-01-12T09:00:00", "2027-01-12T11:00:00", "0982000006");
        settleAtGateway(payment, true);

        clock.set(DAY.plusMinutes(42));
        refundProcessing.process(refundsOf(id).get(0).getId());
        assertThat(booking(id).get("status").asText()).isEqualTo("REFUNDED");
    }

    @Test
    void receptionistCollectsCashAndInvoiceListsCharges() throws Exception {
        clock.set(DAY);
        JsonNode booking = hold("HD-05", "2027-01-12T09:00:00", "2027-01-12T11:00:00", "0982000007");
        long id = booking.get("id").asLong();
        send(post("/api/bookings/" + id + "/counter-payments"), Map.of("method", "CASH", "amount", 1), receptionistAuth())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("AMOUNT_MISMATCH"));
        send(post("/api/bookings/" + id + "/counter-payments"), Map.of("method", "VIETQR", "amount", 100_000), receptionistAuth())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_PAYMENT_METHOD"));
        send(post("/api/bookings/" + id + "/counter-payments"), Map.of("method", "CASH", "amount", 100_000), technicianAuth())
                .andExpect(status().isForbidden());
        send(post("/api/bookings/" + id + "/counter-payments"), Map.of("method", "CASH", "amount", 100_000), receptionistAuth())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        send(post("/api/bookings/" + id + "/payments"), Map.of("method", "CASH"), null)
                .andExpect(status().isUnprocessableEntity());
        send(get("/api/bookings/" + id + "/invoice"), null, receptionistAuth())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAmount").value(100_000))
                .andExpect(jsonPath("$.lines.length()").value(1));

        // Tiền thu tại quầy không tự hoàn qua cổng, quản lý hoàn tay
        send(post("/api/bookings/" + id + "/cancel"), null, receptionistAuth()).andExpect(status().isOk());
        Long refundId = refundsOf(id).get(0).getId();
        assertThat(refunds.findProcessableIds()).doesNotContain(refundId);
        send(post("/api/refunds/" + refundId + "/complete"), null, managerAuth())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"));
    }

    @Test
    void payingTwiceOnlineReusesOpenTransaction() throws Exception {
        clock.set(DAY);
        long id = hold("HD-06", "2027-01-12T09:00:00", "2027-01-12T11:00:00", "0982000008").get("id").asLong();
        assertThat(pay(id).get("paymentId").asLong()).isEqualTo(pay(id).get("paymentId").asLong());
        assertThat(paymentRepository.findByBookingId(id)).hasSize(1);
    }

    private List<Refund> refundsOf(long bookingId) {
        return refundRepository.findByPaymentBookingIdOrderByIdAsc(bookingId);
    }
}
