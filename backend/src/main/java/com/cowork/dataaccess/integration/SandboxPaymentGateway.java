package com.cowork.dataaccess.integration;

import com.cowork.dataaccess.valueobject.Money;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cổng giả lập cho môi trường dev/test, nhớ giao dịch trong RAM. Kết quả thanh toán được bắn về qua
 * {@code POST /api/payments/sandbox/{txn}/complete}; gọi kèm {@code webhook=false} để giả lập webhook bị mất,
 * khi đó đối soát phải tự hỏi lại. Thay bằng adapter của nhà cung cấp thật khi tích hợp.
 */
@Component
public class SandboxPaymentGateway implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(SandboxPaymentGateway.class);
    private static final Transaction UNKNOWN = new Transaction(TransactionState.UNKNOWN, null, null, 0);

    private final Map<String, Transaction> transactionsByKey = new ConcurrentHashMap<>();
    private final Map<String, String> refundsByKey = new ConcurrentHashMap<>();

    @Override
    public CheckoutSession createCheckout(String idempotencyKey, Money amount, String description, LocalDateTime expiresAt) {
        String txn = "SBX-" + UUID.nameUUIDFromBytes(idempotencyKey.getBytes());
        String url = "/api/payments/sandbox/" + txn + "/complete";
        transactionsByKey.putIfAbsent(idempotencyKey, new Transaction(TransactionState.PENDING, txn, url, amount.amount()));
        log.info("[sandbox] Tạo giao dịch {} số tiền {} VND, hết hạn {}", txn, amount.amount(), expiresAt);
        return new CheckoutSession(txn, url);
    }

    @Override
    public Transaction query(String idempotencyKey) {
        return transactionsByKey.getOrDefault(idempotencyKey, UNKNOWN);
    }

    @Override
    public String refund(String idempotencyKey, String gatewayTransactionId, Money amount) {
        return refundsByKey.computeIfAbsent(idempotencyKey, key -> {
            String refundId = "SBX-RF-" + UUID.nameUUIDFromBytes(key.getBytes());
            log.info("[sandbox] Hoàn {} VND cho giao dịch {}: {}", amount.amount(), gatewayTransactionId, refundId);
            return refundId;
        });
    }

    /** Khách trả tiền (hoặc trả lỗi) trên trang của cổng. */
    public void settle(String gatewayTransactionId, boolean success) {
        transactionsByKey.replaceAll((key, t) -> t.gatewayTransactionId().equals(gatewayTransactionId)
                ? new Transaction(success ? TransactionState.PAID : TransactionState.FAILED, t.gatewayTransactionId(),
                t.checkoutUrl(), t.amount())
                : t);
    }
}
