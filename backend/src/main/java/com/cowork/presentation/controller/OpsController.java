package com.cowork.presentation.controller;

import com.cowork.business.service.OpsService;
import com.cowork.business.service.OpsStreamService;
import com.cowork.dto.OpsDtos.Dashboard;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;

/** FR-OPS-03: màn hình vận hành. */
@RestController
@RequestMapping("/api/ops")
class OpsController {

    /** Kết nối sống tối đa 30 phút rồi màn hình tự kết nối lại (token cũng được kiểm lại). */
    private static final long STREAM_TIMEOUT_MS = 30 * 60 * 1000L;

    private final OpsService ops;
    private final OpsStreamService stream;

    OpsController(OpsService ops, OpsStreamService stream) {
        this.ops = ops;
        this.stream = stream;
    }

    @GetMapping("/dashboard")
    @PreAuthorize(Roles.ALL_STAFF)
    Dashboard dashboard(@RequestParam Long branchId, @AuthenticationPrincipal Jwt jwt) {
        return ops.dashboard(branchId, Roles.actorOf(jwt));
    }

    /** SSE: mỗi khi dữ liệu chi nhánh đổi thì gửi sự kiện {@code refresh}, màn hình tự tải lại {@code /dashboard}. */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize(Roles.ALL_STAFF)
    SseEmitter stream(@RequestParam Long branchId, @AuthenticationPrincipal Jwt jwt) throws IOException {
        ops.dashboard(branchId, Roles.actorOf(jwt));
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MS);
        OpsStreamService.Screen screen = () -> send(emitter);
        emitter.onCompletion(() -> stream.unregister(branchId, screen));
        emitter.onTimeout(emitter::complete);
        emitter.send(SseEmitter.event().name("connected").data("ok"));
        stream.register(branchId, screen);
        return emitter;
    }

    private static boolean send(SseEmitter emitter) {
        try {
            emitter.send(SseEmitter.event().name("refresh").data("changed"));
            return true;
        } catch (IOException | IllegalStateException e) {
            // Trình duyệt đã đóng → gỡ màn hình này.
            return false;
        }
    }
}
