package com.cowork.dto;

import com.cowork.dataaccess.enums.StaffRole;

/**
 * Người đang gọi chức năng, lấy từ JWT ở tầng presentation rồi truyền xuống service (UC01, UC23).
 * Service dùng để kiểm tra quyền sở hữu dữ liệu (khách chỉ thấy đơn của mình), không cần biết HTTP hay JWT.
 *
 * @param id   id khách ({@code customer.id}) hoặc id nhân viên ({@code staff.id}); rỗng với khách vãng lai
 * @param role vai trò của nhân viên; rỗng với khách
 * @param branchId chi nhánh của nhân viên; rỗng = thao tác được mọi chi nhánh (FR-AUTH-04)
 * @param bookingId khách vãng lai đã tra cứu đơn bằng mã đơn + SĐT: chỉ thao tác được đúng đơn này; rỗng với người khác
 */
public record Actor(Type type, Long id, StaffRole role, Long branchId, Long bookingId) {

    /** Tên role của khách có tài khoản trong JWT / Spring Security ({@code ROLE_CUSTOMER}). */
    public static final String CUSTOMER_ROLE = "CUSTOMER";

    /** Role của khách vãng lai đã tra cứu đúng một đơn. */
    public static final String GUEST_ROLE = "GUEST_BOOKING";

    /** Khách vãng lai: không gửi token. */
    public static final Actor GUEST = new Actor(Type.GUEST, null, null, null, null);

    public enum Type {
        GUEST,
        CUSTOMER,
        STAFF
    }

    public static Actor customer(Long customerId) {
        return new Actor(Type.CUSTOMER, customerId, null, null, null);
    }

    /** Khách vãng lai đã chứng minh sở hữu đơn {@code bookingId} (mã đơn + SĐT). */
    public static Actor guestOf(Long bookingId) {
        return new Actor(Type.GUEST, null, null, null, bookingId);
    }

    public static Actor staff(Long staffId, StaffRole role) {
        return staff(staffId, role, null);
    }

    public static Actor staff(Long staffId, StaffRole role, Long branchId) {
        return new Actor(Type.STAFF, staffId, role, branchId, null);
    }

    public boolean isCustomer() {
        return type == Type.CUSTOMER;
    }

    public boolean isStaff() {
        return type == Type.STAFF;
    }

    /** Role ghi vào claim {@code roles} của JWT. */
    public String roleName() {
        if (isStaff()) {
            return role.name();
        }
        return isCustomer() ? CUSTOMER_ROLE : GUEST_ROLE;
    }
}
