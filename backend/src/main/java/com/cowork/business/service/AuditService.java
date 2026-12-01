package com.cowork.business.service;

import com.cowork.dataaccess.entity.AuditLog;
import com.cowork.dataaccess.entity.Staff;
import com.cowork.dataaccess.repository.AuditLogRepository;
import com.cowork.dataaccess.repository.StaffRepository;
import com.cowork.dto.Actor;
import com.cowork.dto.AdminDtos.AuditLogResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * FR-OPS-09, NFR-10: nhật ký thao tác chỉnh tiền, đổi chỗ, đền bù, cấu hình giá. Ghi chung transaction với thao tác:
 * thao tác rollback thì không có dòng nhật ký, và không có thao tác nào thiếu nhật ký. Chỉ thêm, không có hàm sửa / xóa.
 */
@Service
@Transactional
public class AuditService {

    private final AuditLogRepository logs;
    private final StaffRepository staff;
    private final ObjectMapper json;
    private final Clock clock;

    public AuditService(AuditLogRepository logs, StaffRepository staff, ObjectMapper json, Clock clock) {
        this.logs = logs;
        this.staff = staff;
        this.json = json;
        this.clock = clock;
    }

    /** Người thao tác không phải nhân viên (hệ thống, khách) thì cột actor để rỗng. */
    public void record(Actor actor, String action, String entityType, Long entityId, Map<String, ?> before, Map<String, ?> after,
                       String reason) {
        Staff by = actor.isStaff() ? staff.getReferenceById(actor.id()) : null;
        AuditLog entry = new AuditLog(by, action, entityType, entityId, toJson(before), toJson(after), reason);
        entry.setCreatedAt(LocalDateTime.now(clock));
        logs.save(entry);
    }

    @Transactional(readOnly = true)
    public Page<AuditLogResponse> search(String entityType, Long entityId, String action, int page, int size) {
        return logs.findAll((root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            if (entityType != null && !entityType.isBlank()) {
                where.add(cb.equal(root.get("entityType"), entityType));
            }
            if (entityId != null) {
                where.add(cb.equal(root.get("entityId"), entityId));
            }
            if (action != null && !action.isBlank()) {
                where.add(cb.equal(root.get("action"), action));
            }
            return cb.and(where.toArray(Predicate[]::new));
        }, PageRequest.of(page, size, Sort.by(Sort.Order.desc("id")))).map(AuditLogResponse::from);
    }

    private String toJson(Map<String, ?> data) {
        if (data == null) {
            return null;
        }
        try {
            return json.writeValueAsString(data);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không ghi được nhật ký kiểm toán", e);
        }
    }
}
