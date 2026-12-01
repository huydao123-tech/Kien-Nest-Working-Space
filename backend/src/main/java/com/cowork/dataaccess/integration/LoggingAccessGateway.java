package com.cowork.dataaccess.integration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Ghi log thay cho thiết bị thật. Thay bằng adapter của nhà cung cấp cửa / Wi-Fi khi tích hợp. */
@Component
class LoggingAccessGateway implements AccessGateway {

    private static final Logger log = LoggerFactory.getLogger(LoggingAccessGateway.class);

    @Override
    public void openDoor(String branchCode, String bookingCode) {
        log.info("[door] Mở cửa {} cho đơn {}", branchCode, bookingCode);
    }

    @Override
    public void provisionWifi(String username, String password) {
        log.info("[wifi] Cấp tài khoản {}", username);
    }

    @Override
    public void revokeWifi(String username) {
        log.info("[wifi] Thu hồi tài khoản {}", username);
    }
}
