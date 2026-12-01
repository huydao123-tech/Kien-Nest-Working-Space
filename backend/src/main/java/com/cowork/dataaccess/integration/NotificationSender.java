package com.cowork.dataaccess.integration;

import com.cowork.dataaccess.enums.NotificationChannel;

/** Cổng ra tới dịch vụ SMS / Zalo ZNS / Email / Push. Gửi lỗi thì ném ngoại lệ để hàng đợi thử lại. */
public interface NotificationSender {

    void send(NotificationChannel channel, Recipient recipient, String message);

    record Recipient(String fullName, String phone, String email) {
    }
}
