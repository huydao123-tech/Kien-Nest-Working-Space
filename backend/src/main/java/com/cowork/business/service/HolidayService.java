package com.cowork.business.service;

import com.cowork.business.exception.ConflictException;
import com.cowork.business.exception.NotFoundException;
import com.cowork.dataaccess.entity.Holiday;
import com.cowork.dataaccess.repository.HolidayRepository;
import com.cowork.dto.AdminDtos.HolidayRequest;
import com.cowork.dto.AdminDtos.HolidayResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** FR-ADM-03: danh sách ngày lễ, dùng để chọn mức giá HOLIDAY. Đơn đã tạo giữ nguyên giá (BR-19). */
@Service
@Transactional
public class HolidayService {

    private final HolidayRepository holidays;

    public HolidayService(HolidayRepository holidays) {
        this.holidays = holidays;
    }

    @Transactional(readOnly = true)
    public List<HolidayResponse> list() {
        return holidays.findAllByOrderByDateAsc().stream().map(HolidayResponse::from).toList();
    }

    public HolidayResponse create(HolidayRequest request) {
        if (holidays.existsByDate(request.date())) {
            throw new ConflictException("HOLIDAY_ALREADY_EXISTS", "Ngày " + request.date() + " đã có trong danh sách");
        }
        Holiday holiday = new Holiday();
        holiday.setDate(request.date());
        holiday.setName(request.name().trim());
        return HolidayResponse.from(holidays.save(holiday));
    }

    public void delete(Long id) {
        holidays.delete(holidays.findById(id).orElseThrow(() -> new NotFoundException("Ngày lễ", id)));
    }
}
