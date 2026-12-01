package com.cowork.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Tham số nghiệp vụ của đơn đặt chỗ, giá trị đầu đọc từ mục {@code booking:} trong application.yml.
 * FR-ADM-04: {@code SettingService} đè giá trị khi quản lý sửa lúc đang chạy, nên các trường là volatile thay vì record.
 */
@ConfigurationProperties(prefix = "booking")
public class BookingProperties {

    private volatile Duration holdDuration;
    private volatile Duration checkInEarlyWindow;
    private volatile Duration overstayGrace;
    private volatile Duration minDuration;
    private volatile Duration changeNotice;
    private volatile Duration noShowGrace;
    private volatile int noShowGracePercent;

    public BookingProperties(@DefaultValue("10m") Duration holdDuration,
                             @DefaultValue("15m") Duration checkInEarlyWindow,
                             @DefaultValue("5m") Duration overstayGrace,
                             @DefaultValue("1h") Duration minDuration,
                             @DefaultValue("2h") Duration changeNotice,
                             @DefaultValue("30m") Duration noShowGrace,
                             @DefaultValue("50") int noShowGracePercent) {
        this.holdDuration = holdDuration;
        this.checkInEarlyWindow = checkInEarlyWindow;
        this.overstayGrace = overstayGrace;
        this.minDuration = minDuration;
        this.changeNotice = changeNotice;
        this.noShowGrace = noShowGrace;
        this.noShowGracePercent = noShowGracePercent;
    }

    /** BR-02: thời gian giữ chỗ tạm khi thanh toán. */
    public Duration holdDuration() {
        return holdDuration;
    }

    public void setHoldDuration(Duration holdDuration) {
        this.holdDuration = holdDuration;
    }

    /** BR-17: được check-in sớm tối đa bao lâu trước giờ bắt đầu. */
    public Duration checkInEarlyWindow() {
        return checkInEarlyWindow;
    }

    public void setCheckInEarlyWindow(Duration checkInEarlyWindow) {
        this.checkInEarlyWindow = checkInEarlyWindow;
    }

    /** BR-06: thời gian ân hạn trước khi tính phụ phí quá giờ. */
    public Duration overstayGrace() {
        return overstayGrace;
    }

    public void setOverstayGrace(Duration overstayGrace) {
        this.overstayGrace = overstayGrace;
    }

    /** UC02: thời lượng đặt tối thiểu (SRS Q1: 1 giờ). */
    public Duration minDuration() {
        return minDuration;
    }

    public void setMinDuration(Duration minDuration) {
        this.minDuration = minDuration;
    }

    /** UC06: hủy đơn / đổi khung giờ phải báo trước ít nhất bấy nhiêu so với giờ bắt đầu (ticket booking.md: 2 giờ). */
    public Duration changeNotice() {
        return changeNotice;
    }

    public void setChangeNotice(Duration changeNotice) {
        this.changeNotice = changeNotice;
    }

    /** BR-16: chờ khách check-in tối đa bấy nhiêu sau giờ bắt đầu, quá thì đơn thành NO_SHOW. */
    public Duration noShowGrace() {
        return noShowGrace;
    }

    public void setNoShowGrace(Duration noShowGrace) {
        this.noShowGrace = noShowGrace;
    }

    /** BR-16: thời gian chờ không vượt quá bấy nhiêu phần trăm thời lượng đơn. */
    public int noShowGracePercent() {
        return noShowGracePercent;
    }

    public void setNoShowGracePercent(int noShowGracePercent) {
        this.noShowGracePercent = noShowGracePercent;
    }
}
