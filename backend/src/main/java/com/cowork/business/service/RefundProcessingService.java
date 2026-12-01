package com.cowork.business.service;

import com.cowork.business.service.RefundService.RefundCommand;
import com.cowork.dataaccess.integration.PaymentGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * FR-PAY-08: hoàn tiền qua cổng theo 3 bước để không gọi mạng trong transaction:
 * transaction 1 nhận yêu cầu (PROCESSING) → gọi cổng → transaction 2 ghi kết quả.
 * Chết giữa chừng thì yêu cầu nằm lại ở PROCESSING; lượt sau gửi lại với cùng khóa chống trùng nên không hoàn hai lần.
 */
@Service
public class RefundProcessingService {

    private static final Logger log = LoggerFactory.getLogger(RefundProcessingService.class);

    private final RefundService refunds;
    private final PaymentGateway gateway;

    public RefundProcessingService(RefundService refunds, PaymentGateway gateway) {
        this.refunds = refunds;
        this.gateway = gateway;
    }

    public void process(Long refundId) {
        Optional<RefundCommand> command = refunds.begin(refundId);
        if (command.isEmpty()) {
            return;
        }
        RefundCommand c = command.get();
        String gatewayRefundId;
        try {
            gatewayRefundId = gateway.refund(c.idempotencyKey(), c.gatewayTransactionId(), c.amount());
        } catch (RuntimeException e) {
            // Lỗi mạng hay lỗi của cổng đều xử lý như nhau: ghi lại để thử lần sau.
            log.warn("Hoàn tiền {} lỗi: {}", refundId, e.getMessage());
            refunds.fail(refundId, e.getMessage());
            return;
        }
        refunds.succeed(refundId, gatewayRefundId);
    }
}
