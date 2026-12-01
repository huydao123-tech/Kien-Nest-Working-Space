package com.cowork.dataaccess.enums;

import java.time.DayOfWeek;

public enum DayType {
    WEEKDAY,
    WEEKEND,
    /** Ngày có trong bảng holiday; loại chỗ chưa có giá ngày lễ thì lấy giá cuối tuần. */
    HOLIDAY;

    public static DayType of(DayOfWeek day) {
        return day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY ? WEEKEND : WEEKDAY;
    }
}
