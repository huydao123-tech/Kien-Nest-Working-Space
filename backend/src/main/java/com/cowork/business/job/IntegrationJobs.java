package com.cowork.business.job;

import com.cowork.business.exception.DomainException;
import com.cowork.business.service.NotificationDispatchService;
import com.cowork.business.service.OpsStreamService;
import com.cowork.business.service.PaymentService;
import com.cowork.business.service.RefundProcessingService;
import com.cowork.business.service.RefundService;
import com.cowork.business.service.SettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;

/** UC25, UC26: các việc định kỳ liên quan hệ thống ngoài (gửi tin, đối soát, hoàn tiền) và đẩy màn hình vận hành. */
@Component
@ConditionalOnProperty(name = "booking.jobs.enabled", havingValue = "true", matchIfMissing = true)
class IntegrationJobs {

    private static final Logger log = LoggerFactory.getLogger(IntegrationJobs.class);

    private final NotificationDispatchService dispatch;
    private final PaymentService payments;
    private final RefundService refunds;
    private final RefundProcessingService refundProcessing;
    private final OpsStreamService opsStream;
    private final SettingService settings;

    IntegrationJobs(NotificationDispatchService dispatch, PaymentService payments, RefundService refunds,
                    RefundProcessingService refundProcessing, OpsStreamService opsStream, SettingService settings) {
        this.dispatch = dispatch;
        this.payments = payments;
        this.refunds = refunds;
        this.refundProcessing = refundProcessing;
        this.opsStream = opsStream;
        this.settings = settings;
    }

    /** Outbox: gửi các tin tới hạn. */
    @Scheduled(fixedDelayString = "${booking.jobs.notification-delay-ms:5000}")
    void sendNotifications() {
        dispatch.findDueIds().forEach(id -> runSafely("tin", id, dispatch::sendOne));
    }

    /** FR-PAY-06: hỏi cổng các giao dịch chưa rõ kết quả. */
    @Scheduled(fixedDelayString = "${booking.jobs.reconcile-delay-ms:60000}")
    void reconcilePayments() {
        payments.findUnsettledIds().forEach(id -> runSafely("giao dịch", id, payments::reconcile));
    }

    /** FR-PAY-08: hoàn tiền qua cổng. */
    @Scheduled(fixedDelayString = "${booking.jobs.refund-delay-ms:60000}")
    void processRefunds() {
        refunds.findProcessableIds().forEach(id -> runSafely("hoàn tiền", id, refundProcessing::process));
    }

    /** NFR-04: báo màn hình vận hành khi dữ liệu đổi. */
    @Scheduled(fixedDelayString = "${booking.jobs.ops-stream-delay-ms:2000}")
    void publishOpsChanges() {
        opsStream.publishChanges();
    }

    /** FR-ADM-04: nhận tham số vừa được sửa ở server khác. */
    @Scheduled(fixedDelayString = "${booking.jobs.settings-refresh-delay-ms:30000}")
    void refreshSettings() {
        settings.refresh();
    }

    private static void runSafely(String what, Long id, Consumer<Long> action) {
        try {
            action.accept(id);
        } catch (ConcurrencyFailureException | DataIntegrityViolationException | DomainException e) {
            // Server khác hoặc webhook vừa xử lý xong dòng này — lượt quét sau sẽ xét lại.
            log.debug("Bỏ qua {} {}: {}", what, id, e.getMessage());
        } catch (RuntimeException e) {
            // Một dòng hỏng (cổng ngoài lỗi mạng...) không được chặn các dòng còn lại của lượt quét.
            log.warn("Lỗi khi xử lý {} {}", what, id, e);
        }
    }
}
