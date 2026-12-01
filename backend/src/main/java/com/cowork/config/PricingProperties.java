package com.cowork.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;

/**
 * BR-03, BR-06: tham số tính tiền, giá trị đầu đọc từ mục {@code pricing:} trong application.yml.
 * FR-ADM-04: hệ số phụ phí sửa được khi đang chạy qua {@code SettingService}.
 */
@ConfigurationProperties(prefix = "pricing")
public class PricingProperties {

    private final int blockMinutes;
    private volatile BigDecimal overstayMultiplier;

    public PricingProperties(@DefaultValue("30") int blockMinutes, @DefaultValue("1.0") BigDecimal overstayMultiplier) {
        this.blockMinutes = blockMinutes;
        this.overstayMultiplier = overstayMultiplier;
    }

    /** Không cho sửa khi đang chạy: price_rule lưu giá theo một block nên đổi kích thước block là đổi luôn ý nghĩa bảng giá. */
    public int blockMinutes() {
        return blockMinutes;
    }

    public BigDecimal overstayMultiplier() {
        return overstayMultiplier;
    }

    public void setOverstayMultiplier(BigDecimal overstayMultiplier) {
        this.overstayMultiplier = overstayMultiplier;
    }
}
