package com.cowork.business.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * NFR-04: báo cho các màn hình vận hành biết dữ liệu chi nhánh đã đổi. Cách làm: mỗi lượt quét so "dấu vân tay" của ảnh chụp
 * với lượt trước, khác thì báo mọi màn hình đang mở. Dữ liệu nguồn là database nên chạy nhiều server vẫn đúng.
 */
@Service
public class OpsStreamService {

    /** Một màn hình đang mở; gửi lỗi (đã đóng trình duyệt) thì trả {@code false} để gỡ ra. */
    public interface Screen {

        boolean refresh();
    }

    private static final Logger log = LoggerFactory.getLogger(OpsStreamService.class);

    private final OpsService ops;
    private final Map<Long, Set<Screen>> screensByBranch = new ConcurrentHashMap<>();
    private final Map<Long, Integer> lastFingerprint = new ConcurrentHashMap<>();

    public OpsStreamService(OpsService ops) {
        this.ops = ops;
    }

    public void register(Long branchId, Screen screen) {
        screensByBranch.computeIfAbsent(branchId, id -> ConcurrentHashMap.newKeySet()).add(screen);
    }

    public void unregister(Long branchId, Screen screen) {
        screensByBranch.getOrDefault(branchId, Set.of()).remove(screen);
    }

    /** Job gọi định kỳ; chi nhánh không có màn hình nào mở thì không đọc database. */
    public void publishChanges() {
        screensByBranch.forEach((branchId, screens) -> {
            if (screens.isEmpty()) {
                return;
            }
            int fingerprint = ops.snapshot(branchId).hashCode();
            Integer previous = lastFingerprint.put(branchId, fingerprint);
            if (previous != null && previous == fingerprint) {
                return;
            }
            log.debug("Chi nhánh {} có thay đổi, báo {} màn hình", branchId, screens.size());
            screens.removeIf(screen -> !screen.refresh());
        });
    }
}
