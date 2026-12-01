package com.cowork;

import com.cowork.business.service.NotificationDispatchService;
import com.cowork.dataaccess.entity.NotificationJob;
import com.cowork.dataaccess.enums.NotificationJobStatus;
import com.cowork.dataaccess.enums.NotificationType;
import com.cowork.dataaccess.repository.NotificationJobRepository;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** notification.md Prompt 2: hàng đợi thông báo, nhắc lịch. Ngày riêng: 11/01/2027 (HD-01, HD-02, HD-03). */
class OutboxIntegrationTest extends ApiTest {

    private static final LocalDateTime DAY = LocalDateTime.of(2027, 1, 11, 7, 0);

    @Autowired
    NotificationDispatchService dispatch;

    @Autowired
    NotificationJobRepository jobs;

    @Test
    void confirmationIsQueuedThenSentOnce() throws Exception {
        clock.set(DAY);
        long id = paidBooking("HD-01", "2027-01-11T09:00:00", "2027-01-11T11:00:00", "0981000001").get("id").asLong();

        NotificationJob job = find(id, NotificationType.BOOKING_CONFIRMED).get(0);
        assertThat(job.getStatus()).isEqualTo(NotificationJobStatus.SCHEDULED);
        assertThat(dispatch.findDueIds()).contains(job.getId());
        dispatch.sendOne(job.getId());
        dispatch.sendOne(job.getId());

        NotificationJob sent = jobs.findById(job.getId()).orElseThrow();
        assertThat(sent.getStatus()).isEqualTo(NotificationJobStatus.SENT);
        assertThat(sent.getAttempts()).isEqualTo(1);
    }

    @Test
    void reminderFollowsRescheduleAndCancellation() throws Exception {
        clock.set(DAY);
        JsonNode booking = paidBooking("HD-02", "2027-01-11T13:00:00", "2027-01-11T15:00:00", "0981000002");
        long id = booking.get("id").asLong();
        assertThat(scheduledReminders(id)).containsExactly(DAY.withHour(12).withMinute(30));

        send(post("/api/bookings/" + id + "/reschedule"), Map.of("startAt", "2027-01-11T14:00:00", "endAt", "2027-01-11T16:00:00"),
                receptionistAuth()).andExpect(status().isOk());
        assertThat(scheduledReminders(id)).containsExactly(DAY.withHour(13).withMinute(30));

        send(post("/api/bookings/" + id + "/cancel"), null, receptionistAuth()).andExpect(status().isOk());
        assertThat(scheduledReminders(id)).isEmpty();
    }

    @Test
    void reminderIsDroppedWhenBookingIsNoLongerConfirmed() throws Exception {
        clock.set(DAY);
        JsonNode booking = paidBooking("HD-03", "2027-01-11T09:00:00", "2027-01-11T11:00:00", "0981000003");
        long id = booking.get("id").asLong();
        Long reminder = find(id, NotificationType.CHECK_IN_REMINDER).get(0).getId();

        dispatch.sendOne(reminder);
        assertThat(jobs.findById(reminder).orElseThrow().getStatus()).isEqualTo(NotificationJobStatus.SCHEDULED);

        clock.set(DAY.withHour(8).withMinute(50));
        send(post("/api/bookings/" + id + "/check-in"), null, receptionistAuth()).andExpect(status().isOk());
        dispatch.sendOne(reminder);
        assertThat(jobs.findById(reminder).orElseThrow().getStatus()).isEqualTo(NotificationJobStatus.CANCELLED);
    }

    private List<NotificationJob> find(long bookingId, NotificationType type) {
        return jobs.findByBookingIdOrderByIdAsc(bookingId).stream().filter(j -> j.getType() == type).toList();
    }

    private List<LocalDateTime> scheduledReminders(long bookingId) {
        return find(bookingId, NotificationType.CHECK_IN_REMINDER).stream()
                .filter(j -> j.getStatus() == NotificationJobStatus.SCHEDULED)
                .map(NotificationJob::getSendAt).toList();
    }
}
