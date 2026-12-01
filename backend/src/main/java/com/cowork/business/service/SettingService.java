package com.cowork.business.service;

import com.cowork.business.exception.DomainException;
import com.cowork.business.exception.NotFoundException;
import com.cowork.config.BookingProperties;
import com.cowork.config.PricingProperties;
import com.cowork.dataaccess.entity.SystemSetting;
import com.cowork.dataaccess.repository.StaffRepository;
import com.cowork.dataaccess.repository.SystemSettingRepository;
import com.cowork.dto.Actor;
import com.cowork.dto.AdminDtos.SettingResponse;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * FR-ADM-04: xem và sửa tham số nghiệp vụ khi đang chạy. Giá trị sửa lưu ở {@code system_setting} và đè application.yml;
 * {@link #refresh} đọc lại định kỳ để các server khác cũng nhận giá trị mới. Đơn đã tạo không bị ảnh hưởng.
 */
@Service
@Transactional
public class SettingService {

    private final SystemSettingRepository settings;
    private final StaffRepository staff;
    private final AuditService audit;
    private final Clock clock;
    private final Map<String, Definition> definitions = new LinkedHashMap<>();

    public SettingService(SystemSettingRepository settings, StaffRepository staff, AuditService audit, Clock clock,
                          BookingProperties booking, PricingProperties pricing) {
        this.settings = settings;
        this.staff = staff;
        this.audit = audit;
        this.clock = clock;
        minutes("booking.hold-duration", "Thời gian giữ chỗ khi thanh toán", 5, 10, booking::holdDuration, booking::setHoldDuration);
        minutes("booking.check-in-early-window", "Được check-in sớm tối đa", 0, 60, booking::checkInEarlyWindow, booking::setCheckInEarlyWindow);
        minutes("booking.overstay-grace", "Ân hạn trước khi tính phụ phí quá giờ", 0, 60, booking::overstayGrace, booking::setOverstayGrace);
        minutes("booking.min-duration", "Thời lượng đặt tối thiểu", 30, 480, booking::minDuration, booking::setMinDuration);
        minutes("booking.change-notice", "Hủy / đổi chỗ phải báo trước", 0, 2880, booking::changeNotice, booking::setChangeNotice);
        minutes("booking.no-show-grace", "Chờ khách check-in tối đa", 5, 240, booking::noShowGrace, booking::setNoShowGrace);
        define("booking.no-show-grace-percent", "Thời gian chờ không quá % thời lượng đơn", "%", new BigDecimal(1), new BigDecimal(100), true,
                () -> new BigDecimal(booking.noShowGracePercent()), v -> booking.setNoShowGracePercent(v.intValueExact()));
        define("pricing.overstay-multiplier", "Hệ số phụ phí quá giờ", "lần", new BigDecimal("0.5"), new BigDecimal(5), false,
                pricing::overstayMultiplier, pricing::setOverstayMultiplier);
    }

    @Transactional(readOnly = true)
    public List<SettingResponse> list() {
        return definitions.entrySet().stream().map(e -> toResponse(e.getKey(), e.getValue())).toList();
    }

    public SettingResponse update(String key, String value, Actor actor) {
        Definition definition = definition(key);
        BigDecimal parsed = parse(key, definition, value);
        String before = definition.current.get().toPlainString();
        SystemSetting setting = settings.findByKey(key).orElseGet(SystemSetting::new);
        setting.setKey(key);
        setting.setValue(parsed.toPlainString());
        setting.setUpdatedBy(staff.getReferenceById(actor.id()));
        setting.setUpdatedAt(LocalDateTime.now(clock));
        settings.saveAndFlush(setting);
        audit.record(actor, "SETTING_CHANGED", "system_setting", setting.getId(), Map.of("value", before),
                Map.of("key", key, "value", parsed.toPlainString()), null);
        definition.apply.accept(parsed);
        return toResponse(key, definition);
    }

    /** Nạp giá trị trong database lúc khởi động và định kỳ. Giá trị hỏng (sửa tay ngoài giới hạn) thì bỏ qua. */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional(readOnly = true)
    public void refresh() {
        for (SystemSetting setting : settings.findAll()) {
            Definition definition = definitions.get(setting.getKey());
            if (definition != null) {
                definition.apply.accept(parse(setting.getKey(), definition, setting.getValue()));
            }
        }
    }

    private SettingResponse toResponse(String key, Definition d) {
        return new SettingResponse(key, d.label, d.unit, d.current.get().toPlainString(), d.min.toPlainString(),
                d.max.toPlainString(), settings.findByKey(key).isPresent());
    }

    private Definition definition(String key) {
        Definition definition = definitions.get(key);
        if (definition == null) {
            throw new NotFoundException("Tham số", key);
        }
        return definition;
    }

    private static BigDecimal parse(String key, Definition d, String value) {
        BigDecimal parsed;
        try {
            parsed = new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            throw new DomainException("INVALID_SETTING", key + ": giá trị phải là số");
        }
        boolean fractional = parsed.stripTrailingZeros().scale() > 0;
        if ((d.integer && fractional) || parsed.compareTo(d.min) < 0 || parsed.compareTo(d.max) > 0) {
            throw new DomainException("INVALID_SETTING", d.label + " phải từ " + d.min.toPlainString() + " đến "
                    + d.max.toPlainString() + " " + d.unit);
        }
        return parsed;
    }

    private void minutes(String key, String label, int min, int max, Supplier<Duration> current, Consumer<Duration> apply) {
        define(key, label, "phút", new BigDecimal(min), new BigDecimal(max), true,
                () -> new BigDecimal(current.get().toMinutes()), v -> apply.accept(Duration.ofMinutes(v.longValueExact())));
    }

    private void define(String key, String label, String unit, BigDecimal min, BigDecimal max, boolean integer,
                        Supplier<BigDecimal> current, Consumer<BigDecimal> apply) {
        definitions.put(key, new Definition(label, unit, min, max, integer, current, apply));
    }

    private record Definition(String label, String unit, BigDecimal min, BigDecimal max, boolean integer,
                              Supplier<BigDecimal> current, Consumer<BigDecimal> apply) {
    }
}
