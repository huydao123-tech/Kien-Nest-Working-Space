package com.cowork.business.service;

import com.cowork.config.NotificationProperties;
import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.entity.Customer;
import com.cowork.dataaccess.entity.NotificationJob;
import com.cowork.dataaccess.entity.Staff;
import com.cowork.dataaccess.enums.BookingStatus;
import com.cowork.dataaccess.enums.NotificationChannel;
import com.cowork.dataaccess.enums.NotificationJobStatus;
import com.cowork.dataaccess.enums.NotificationType;
import com.cowork.dataaccess.enums.StaffRole;
import com.cowork.dataaccess.integration.NotificationSender.Recipient;
import com.cowork.dataaccess.integration.NotificationSender;
import com.cowork.dataaccess.repository.NotificationJobRepository;
import com.cowork.dataaccess.valueobject.ContactInfo;
import com.cowork.support.MutableClock;
import com.cowork.support.TestCaseLogRule;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unit test {@link NotificationDispatchService}: gửi, thử lại, đổi kênh dự phòng, bỏ cuộc (notification.md Prompt 2). */
public class NotificationDispatchServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 3, 9, 0);
    private static final Long JOB_ID = 7L;

    @Rule
    public final TestCaseLogRule log = new TestCaseLogRule();

    private NotificationJobRepository jobs;
    private NotificationSender sender;
    private NotificationDispatchService service;
    private NotificationJob job;
    private Customer customer;
    private Booking booking;

    @Before
    public void setUp() {
        jobs = mock(NotificationJobRepository.class);
        sender = mock(NotificationSender.class);
        MutableClock clock = new MutableClock(ZoneId.of("Asia/Ho_Chi_Minh"));
        clock.set(NOW);
        service = new NotificationDispatchService(jobs, sender, new NotificationProperties(Duration.ofMinutes(30), 5, 2, Duration.ofSeconds(30), 50), clock);
        customer = new Customer();
        customer.setContact(new ContactInfo("Lê C", "0911222333", "c@example.com"));
        booking = new Booking();
        booking.setStatus(BookingStatus.CONFIRMED);
        job = new NotificationJob(customer, booking, NotificationType.BOOKING_CONFIRMED, NotificationChannel.ZALO, NOW);
        job.setId(JOB_ID);
        job.setMessage("Nội dung");
        when(jobs.lockSkippingLocked(JOB_ID)).thenReturn(Optional.of(job));
    }

    // Viewpoint: VP3
    @Test
    public void test_sendOne_Success_001() {
        // Cận dưới: đúng giờ gửi → gửi đúng kênh của khách, ghi SENT.
        log.input("jobId = {}", JOB_ID);

        service.sendOne(JOB_ID);

        log.output("status = {}, attempts = {}, sentAt = {}", job.getStatus(), job.getAttempts(), job.getSentAt());
        assertEquals(NotificationJobStatus.SENT, job.getStatus());
        assertEquals(1, job.getAttempts());
        assertEquals(NOW, job.getSentAt());
        verify(sender).send(NotificationChannel.ZALO, new Recipient("Lê C", "0911222333", "c@example.com"), "Nội dung");
    }

    // Viewpoint: VP3
    @Test
    public void test_sendOne_OneSecondBeforeDue_002() {
        // Chưa tới giờ (sớm 1 giây) → không gửi.
        job.setSendAt(NOW.plusSeconds(1));
        log.input("jobId = {}", JOB_ID);

        service.sendOne(JOB_ID);

        log.output("status = {}", job.getStatus());
        assertEquals(NotificationJobStatus.SCHEDULED, job.getStatus());
        verify(sender, never()).send(any(), any(), anyString());
    }

    // Viewpoint: VP7
    @Test
    public void test_sendOne_LockedByOtherServer_003() {
        // Server khác đang giữ dòng (SKIP LOCKED trả rỗng) → không gửi trùng.
        when(jobs.lockSkippingLocked(JOB_ID)).thenReturn(Optional.empty());
        log.input("jobId = {}", JOB_ID);

        service.sendOne(JOB_ID);

        log.output("attempts = {}", job.getAttempts());
        assertEquals(0, job.getAttempts());
        verify(sender, never()).send(any(), any(), anyString());
    }

    // Viewpoint: VP3
    @Test
    public void test_sendOne_AlreadySent_004() {
        // Đã gửi rồi → không gửi lại.
        job.setStatus(NotificationJobStatus.SENT);
        log.input("jobId = {}", JOB_ID);

        service.sendOne(JOB_ID);

        log.output("attempts = {}", job.getAttempts());
        assertEquals(0, job.getAttempts());
        verify(sender, never()).send(any(), any(), anyString());
    }

    // Viewpoint: VP9, VP3
    @Test
    public void test_sendOne_FirstFailure_005() {
        // Lỗi lần 1: hẹn thử lại sau 30 giây, giữ nguyên kênh, ghi lỗi.
        sendFails("Zalo timeout");
        log.input("jobId = {}", JOB_ID);

        service.sendOne(JOB_ID);

        log.output("status = {}, nextAttemptAt = {}, channel = {}, lastError = {}", job.getStatus(), job.getNextAttemptAt(),
                job.getChannel(), job.getLastError());
        assertEquals(NotificationJobStatus.SCHEDULED, job.getStatus());
        assertEquals(NOW.plusSeconds(30), job.getNextAttemptAt());
        assertEquals(NotificationChannel.ZALO, job.getChannel());
        assertEquals("Zalo timeout", job.getLastError());
    }

    // Viewpoint: VP9, VP3
    @Test
    public void test_sendOne_SecondFailureSwitchesChannel_006() {
        // FR-NOTI-06: lỗi lần 2 trên Zalo → chuyển SMS, chờ gấp đôi (60 giây).
        job.setAttempts(1);
        sendFails("Zalo timeout");
        log.input("jobId = {}", JOB_ID);

        service.sendOne(JOB_ID);

        log.output("channel = {}, nextAttemptAt = {}", job.getChannel(), job.getNextAttemptAt());
        assertEquals(NotificationChannel.SMS, job.getChannel());
        assertEquals(NOW.plusSeconds(60), job.getNextAttemptAt());
    }

    // Viewpoint: VP9, VP7
    @Test
    public void test_sendOne_SmsFailsWithoutEmail_007() {
        // Khách không có email: SMS lỗi thì không có kênh khác, giữ SMS.
        customer.setContact(new ContactInfo("Lê C", "0911222333", null));
        job.setChannel(NotificationChannel.SMS);
        job.setAttempts(1);
        sendFails("SMS lỗi");
        log.input("jobId = {}", JOB_ID);

        service.sendOne(JOB_ID);

        log.output("channel = {}", job.getChannel());
        assertEquals(NotificationChannel.SMS, job.getChannel());
    }

    // Viewpoint: VP9, VP7
    @Test
    public void test_sendOne_SmsFailsWithEmail_008() {
        // Khách có email: SMS lỗi hai lần → chuyển email.
        job.setChannel(NotificationChannel.SMS);
        job.setAttempts(1);
        sendFails("SMS lỗi");
        log.input("jobId = {}", JOB_ID);

        service.sendOne(JOB_ID);

        log.output("channel = {}", job.getChannel());
        assertEquals(NotificationChannel.EMAIL, job.getChannel());
    }

    // Viewpoint: VP9, VP3
    @Test
    public void test_sendOne_MaxAttemptsReached_009() {
        // Cận trên: lỗi lần thứ 5 → FAILED, không hẹn nữa.
        job.setAttempts(4);
        sendFails("Lỗi mạng");
        log.input("jobId = {}", JOB_ID);

        service.sendOne(JOB_ID);

        log.output("status = {}, attempts = {}, nextAttemptAt = {}", job.getStatus(), job.getAttempts(), job.getNextAttemptAt());
        assertEquals(NotificationJobStatus.FAILED, job.getStatus());
        assertEquals(5, job.getAttempts());
        assertNull(job.getNextAttemptAt());
    }

    // Viewpoint: VP3
    @Test
    public void test_sendOne_ReminderOfCancelledBooking_010() {
        // Nhắc lịch của đơn đã hủy → CANCELLED, không gửi.
        job.setType(NotificationType.CHECK_IN_REMINDER);
        booking.setStatus(BookingStatus.CANCELLED);
        log.input("jobId = {}", JOB_ID);

        service.sendOne(JOB_ID);

        log.output("status = {}", job.getStatus());
        assertEquals(NotificationJobStatus.CANCELLED, job.getStatus());
        verify(sender, never()).send(any(), any(), anyString());
    }

    // Viewpoint: VP3
    @Test
    public void test_sendOne_EndWarningAfterCheckOut_011() {
        // Cảnh báo hết giờ nhưng khách đã check-out → CANCELLED.
        job.setType(NotificationType.END_WARNING);
        booking.setStatus(BookingStatus.COMPLETED);
        log.input("jobId = {}", JOB_ID);

        service.sendOne(JOB_ID);

        log.output("status = {}", job.getStatus());
        assertEquals(NotificationJobStatus.CANCELLED, job.getStatus());
    }

    // Viewpoint: VP7
    @Test
    public void test_sendOne_StaffAlert_012() {
        // Tin nội bộ: người nhận là nhân viên, chỉ có email.
        NotificationJob alert = new NotificationJob(null, null, NotificationType.STAFF_ALERT, NotificationChannel.EMAIL, NOW);
        alert.setStaff(new Staff(null, "Ngô Huy", "huy@cowork.example", "hash", StaffRole.RECEPTIONIST, 0));
        alert.setMessage("Cảnh báo");
        when(jobs.lockSkippingLocked(JOB_ID)).thenReturn(Optional.of(alert));
        log.input("jobId = {}", JOB_ID);

        service.sendOne(JOB_ID);

        log.output("status = {}", alert.getStatus());
        assertEquals(NotificationJobStatus.SENT, alert.getStatus());
        verify(sender).send(NotificationChannel.EMAIL, new Recipient("Ngô Huy", null, "huy@cowork.example"), "Cảnh báo");
    }

    // Viewpoint: VP1, VP9
    @Test
    public void test_sendOne_ErrorLongerThanColumn_013() {
        // Lỗi dài hơn cột last_error (500 ký tự) → cắt còn 500.
        sendFails("x".repeat(501));
        log.input("jobId = {}", JOB_ID);

        service.sendOne(JOB_ID);

        log.output("length = {}", job.getLastError().length());
        assertEquals(500, job.getLastError().length());
    }

    private void sendFails(String message) {
        doThrow(new IllegalStateException(message)).when(sender).send(any(), any(), anyString());
    }
}
