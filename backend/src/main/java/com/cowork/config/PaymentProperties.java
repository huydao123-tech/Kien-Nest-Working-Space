package com.cowork.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Đối soát và hoàn tiền (thanh-toan.md), đọc từ mục {@code payment:} trong application.yml.
 *
 * @param extraPaymentTtl   khoản phát sinh trả online: giao dịch sống bao lâu
 * @param reconcileAfter    giao dịch chưa có kết quả quá bấy nhiêu thì chủ động hỏi cổng
 * @param reconcileGiveUp   quá bấy nhiêu mà cổng vẫn không biết giao dịch thì coi là thất bại
 * @param refundMaxAttempts gọi API hoàn tiền lỗi tối đa bấy nhiêu lần thì chuyển FAILED và báo quản lý
 * @param refundStuckAfter  yêu cầu PROCESSING quá bấy nhiêu thì gửi lại (cùng khóa chống trùng)
 * @param relocateWindow    BR-11: tiền về trễ, khách có bấy nhiêu để chọn chỗ tương đương trước khi tự hoàn tiền
 */
@ConfigurationProperties(prefix = "payment")
public record PaymentProperties(
        @DefaultValue("15m") Duration extraPaymentTtl,
        @DefaultValue("2m") Duration reconcileAfter,
        @DefaultValue("24h") Duration reconcileGiveUp,
        @DefaultValue("5") int refundMaxAttempts,
        @DefaultValue("5m") Duration refundStuckAfter,
        @DefaultValue("30m") Duration relocateWindow) {
}
