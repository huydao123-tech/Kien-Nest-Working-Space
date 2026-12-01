package com.cowork.business.service;

import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.entity.Branch;
import com.cowork.dataaccess.entity.WifiCredential;
import com.cowork.dataaccess.integration.AccessGateway;
import com.cowork.dataaccess.repository.WifiCredentialRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;

/**
 * UC07, UC09: mở cửa và tài khoản Wi-Fi của đơn. Thông tin lưu cùng transaction check-in / check-out; lệnh sang thiết bị
 * gọi sau khi commit. Thiết bị lỗi thì chỉ ghi log để quầy xử lý tay, không làm hỏng check-in của khách.
 */
@Service
@Transactional
public class AccessService {

    private static final Logger log = LoggerFactory.getLogger(AccessService.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String PASSWORD_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789";
    private static final int PASSWORD_LENGTH = 10;

    private final WifiCredentialRepository credentials;
    private final AccessGateway gateway;
    private final Clock clock;

    public AccessService(WifiCredentialRepository credentials, AccessGateway gateway, Clock clock) {
        this.credentials = credentials;
        this.gateway = gateway;
        this.clock = clock;
    }

    /** FR-CHK-02: cấp Wi-Fi và mở cửa khi check-in. */
    public void grant(Booking booking) {
        WifiCredential credential = credentials.findByBookingId(booking.getId()).orElseGet(WifiCredential::new);
        credential.setBooking(booking);
        credential.setUsername(booking.getCode().toLowerCase(Locale.ROOT));
        credential.setPassword(randomPassword());
        credential.setGrantedAt(LocalDateTime.now(clock));
        credential.setRevokedAt(null);
        credentials.save(credential);
        Branch branch = BranchAccess.branchOf(booking.getResource());
        String branchCode = branch == null ? "-" : branch.getCode();
        String bookingCode = booking.getCode();
        AfterCommit.run(() -> safely("mở cửa", () -> gateway.openDoor(branchCode, bookingCode)));
        AfterCommit.run(() -> safely("cấp Wi-Fi", () -> gateway.provisionWifi(credential.getUsername(), credential.getPassword())));
    }

    /** FR-CHK-08: thu hồi Wi-Fi khi check-out. Đơn không có Wi-Fi (check-in trước khi có chức năng) thì bỏ qua. */
    public void revoke(Booking booking) {
        credentials.findByBookingId(booking.getId())
                .filter(c -> c.getRevokedAt() == null)
                .ifPresent(c -> {
                    c.setRevokedAt(LocalDateTime.now(clock));
                    AfterCommit.run(() -> safely("thu hồi Wi-Fi", () -> gateway.revokeWifi(c.getUsername())));
                });
    }

    /** Wi-Fi đang dùng được của đơn. */
    @Transactional(readOnly = true)
    public Optional<WifiCredential> activeWifi(Long bookingId) {
        return credentials.findByBookingId(bookingId).filter(c -> c.getRevokedAt() == null);
    }

    private static void safely(String what, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            // Thiết bị ngoài lỗi không được làm hỏng check-in / check-out đã commit; quầy xử lý tay.
            log.error("Không {} được: {}", what, e.getMessage());
        }
    }

    private static String randomPassword() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < PASSWORD_LENGTH; i++) {
            sb.append(PASSWORD_ALPHABET.charAt(RANDOM.nextInt(PASSWORD_ALPHABET.length())));
        }
        return sb.toString();
    }
}
