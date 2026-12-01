package com.cowork.dataaccess.enums;

public enum PaymentMethod {
    VIETQR,
    E_WALLET,
    CARD,
    /** Thu tiền mặt tại quầy (FR-PAY-09). */
    CASH,
    /** Quẹt thẻ qua máy POS tại quầy (FR-PAY-09). */
    POS;

    /** Thu tại quầy, không đi qua cổng thanh toán. */
    public boolean isCounter() {
        return this == CASH || this == POS;
    }
}
