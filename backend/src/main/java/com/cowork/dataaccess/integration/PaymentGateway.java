package com.cowork.dataaccess.integration;

import com.cowork.dataaccess.valueobject.Money;

import java.time.LocalDateTime;

/** Cổng ra tới nhà cung cấp thanh toán (VietQR, ví điện tử, thẻ). Gọi qua mạng nên KHÔNG gọi bên trong transaction. */
public interface PaymentGateway {

    /** Tạo giao dịch. Gọi lại với cùng {@code idempotencyKey} phải trả về đúng giao dịch cũ (FR-PAY-02). */
    CheckoutSession createCheckout(String idempotencyKey, Money amount, String description, LocalDateTime expiresAt);

    /** FR-PAY-06: hỏi kết quả một giao dịch theo khóa chống trùng của hệ thống. */
    Transaction query(String idempotencyKey);

    /** FR-PAY-08: hoàn tiền. Gọi lại với cùng {@code idempotencyKey} không được hoàn lần hai. Trả về mã hoàn của cổng. */
    String refund(String idempotencyKey, String gatewayTransactionId, Money amount);

    record CheckoutSession(String gatewayTransactionId, String checkoutUrl) {
    }

    enum TransactionState {
        /** Cổng không có giao dịch này. */
        UNKNOWN,
        PENDING,
        PAID,
        FAILED
    }

    /** {@code gatewayTransactionId}, {@code amount} rỗng / 0 khi UNKNOWN. */
    record Transaction(TransactionState state, String gatewayTransactionId, String checkoutUrl, long amount) {
    }
}
