package com.cowork.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Hàng đợi thông báo (notification.md Prompt 2), đọc từ mục {@code notification:} trong application.yml.
 *
 * @param reminderBefore   FR-NOTI-02: nhắc lịch trước giờ bắt đầu bao lâu
 * @param maxAttempts      gửi lỗi tối đa bấy nhiêu lần thì chuyển FAILED
 * @param attemptsPerChannel số lần thử trên một kênh trước khi chuyển sang kênh dự phòng (FR-NOTI-06)
 * @param retryDelay       chờ trước lần thử lại đầu tiên; mỗi lần sau chờ gấp đôi
 * @param batchSize        số tin tối đa mỗi lượt quét
 */
@ConfigurationProperties(prefix = "notification")
public record NotificationProperties(
        @DefaultValue("30m") Duration reminderBefore,
        @DefaultValue("5") int maxAttempts,
        @DefaultValue("2") int attemptsPerChannel,
        @DefaultValue("30s") Duration retryDelay,
        @DefaultValue("50") int batchSize) {
}
