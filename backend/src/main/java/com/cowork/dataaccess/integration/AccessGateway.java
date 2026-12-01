package com.cowork.dataaccess.integration;

/** Cổng ra tới hệ thống kiểm soát cửa và Wi-Fi (SRS 6.3). */
public interface AccessGateway {

    void openDoor(String branchCode, String bookingCode);

    void provisionWifi(String username, String password);

    void revokeWifi(String username);
}
