package com.cowork.dataaccess.enums;

public enum MembershipPassStatus {
    /** Đã chọn mua, chờ thanh toán; chưa dùng được. */
    PENDING_PAYMENT,
    ACTIVE,
    EXPIRED,
    USED_UP,
    /** Mua nhưng không thanh toán. */
    CANCELLED
}

