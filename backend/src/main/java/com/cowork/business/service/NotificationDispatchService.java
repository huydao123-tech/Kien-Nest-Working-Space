package com.cowork.business.service;

import com.cowork.config.NotificationProperties;
import com.cowork.dataaccess.entity.NotificationJob;
import com.cowork.dataaccess.enums.BookingStatus;
import com.cowork.dataaccess.enums.NotificationChannel;
import com.cowork.dataaccess.enums.NotificationJobStatus;
import com.cowork.dataaccess.integration.NotificationSender.Recipient;
import com.cowork.dataaccess.integration.NotificationSender;
import com.cowork.dataaccess.repository.NotificationJobRepository;
import com.cowork.dataaccess.valueobject.ContactInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Nửa sau của outbox: đọc tin SCHEDULED tới hạn rồi gửi (NFR-06).
 * <ul>
 *   <li>Mỗi tin một transaction: khóa dòng (bỏ qua dòng server khác đang giữ) → gửi → SENT.</li>
 *   <li>Gửi lỗi: hẹn thử lại, chờ 30s, 60s, 120s...; thử hết lượt trên một kênh thì đổi kênh dự phòng (FR-NOTI-06);
 *       quá {@code max-attempts} thì FAILED.</li>
 *   <li>Đảm bảo "ít nhất một lần": server chết đúng lúc đã gửi nhưng chưa commit thì tin có thể được gửi lại.</li>
 * </ul>
 */
@Service
@Transactional
public class NotificationDispatchService {

    private static final Logger log = LoggerFactory.getLogger(NotificationDispatchService.class);
    private static final int MAX_ERROR_LENGTH = 500;

    private final NotificationJobRepository jobs;
    private final NotificationSender sender;
    private final NotificationProperties properties;
    private final Clock clock;

    public NotificationDispatchService(NotificationJobRepository jobs, NotificationSender sender,
                                       NotificationProperties properties, Clock clock) {
        this.jobs = jobs;
        this.sender = sender;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Long> findDueIds() {
        return jobs.findDueIds(NotificationJobStatus.SCHEDULED, now(), PageRequest.of(0, properties.batchSize()));
    }

    /** Gửi một tin. Tin đang bị server khác xử lý, đã gửi hoặc chưa tới hạn thì bỏ qua. */
    public void sendOne(Long jobId) {
        NotificationJob job = jobs.lockSkippingLocked(jobId).orElse(null);
        LocalDateTime now = now();
        if (job == null || job.getStatus() != NotificationJobStatus.SCHEDULED || isBeforeDue(job, now)) {
            return;
        }
        if (!isStillRelevant(job)) {
            job.setStatus(NotificationJobStatus.CANCELLED);
            return;
        }
        job.setAttempts(job.getAttempts() + 1);
        try {
            sender.send(job.getChannel(), recipientOf(job), job.getMessage());
            job.setStatus(NotificationJobStatus.SENT);
            job.setSentAt(now);
            job.setLastError(null);
        } catch (RuntimeException e) {
            // Kênh gửi ném lỗi gì cũng chỉ ảnh hưởng tin này; ghi lại để thử lần sau.
            onFailure(job, e, now);
        }
    }

    private void onFailure(NotificationJob job, RuntimeException error, LocalDateTime now) {
        String message = String.valueOf(error.getMessage());
        job.setLastError(message.length() > MAX_ERROR_LENGTH ? message.substring(0, MAX_ERROR_LENGTH) : message);
        if (job.getAttempts() >= properties.maxAttempts()) {
            job.setStatus(NotificationJobStatus.FAILED);
            log.warn("Tin {} gửi lỗi {} lần, bỏ cuộc: {}", job.getId(), job.getAttempts(), message);
            return;
        }
        Duration wait = properties.retryDelay().multipliedBy(1L << (job.getAttempts() - 1));
        job.setNextAttemptAt(now.plus(wait));
        if (job.getAttempts() % properties.attemptsPerChannel() == 0) {
            job.setChannel(fallbackOf(job));
        }
    }

    /** FR-NOTI-06: kênh dự phòng. SMS lỗi thì sang email nếu người nhận có email; các kênh khác lỗi thì về SMS. */
    private static NotificationChannel fallbackOf(NotificationJob job) {
        Recipient recipient = recipientOf(job);
        if (recipient.phone() == null) {
            return NotificationChannel.EMAIL;
        }
        if (job.getChannel() == NotificationChannel.SMS) {
            return recipient.email() == null ? NotificationChannel.SMS : NotificationChannel.EMAIL;
        }
        return NotificationChannel.SMS;
    }

    private static Recipient recipientOf(NotificationJob job) {
        if (job.getStaff() != null) {
            return new Recipient(job.getStaff().getFullName(), null, job.getStaff().getEmail());
        }
        ContactInfo contact = job.getCustomer().getContact();
        return new Recipient(contact.fullName(), contact.phone(), contact.hasEmail() ? contact.email() : null);
    }

    /** Tin hẹn giờ có thể đã lỗi thời khi tới lúc gửi: nhắc lịch chỉ cho đơn còn CONFIRMED, cảnh báo hết giờ chỉ cho khách đang ngồi. */
    private static boolean isStillRelevant(NotificationJob job) {
        return switch (job.getType()) {
            case CHECK_IN_REMINDER -> job.getBooking().getStatus() == BookingStatus.CONFIRMED;
            case END_WARNING -> job.getBooking().getStatus() == BookingStatus.CHECKED_IN;
            default -> true;
        };
    }

    private static boolean isBeforeDue(NotificationJob job, LocalDateTime now) {
        LocalDateTime due = job.getNextAttemptAt() == null ? job.getSendAt() : job.getNextAttemptAt();
        return now.isBefore(due);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
