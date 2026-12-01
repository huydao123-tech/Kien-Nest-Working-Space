package com.cowork.business.exception;

/** Đã đăng nhập, đúng vai trò nhưng dữ liệu thuộc phạm vi khác (ví dụ chi nhánh khác) → HTTP 403. */
public class ForbiddenException extends DomainException {

    public ForbiddenException(String code, String message) {
        super(code, message);
    }
}
