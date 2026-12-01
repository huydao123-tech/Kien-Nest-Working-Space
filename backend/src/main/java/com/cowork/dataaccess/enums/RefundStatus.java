package com.cowork.dataaccess.enums;

public enum RefundStatus {
    REQUESTED,
    /** Đã gửi yêu cầu sang cổng, chưa rõ kết quả. */
    PROCESSING,
    REFUNDED,
    FAILED,
    /** Không hoàn nữa vì khách đã chọn chỗ khác (BR-11). */
    CANCELLED
}

