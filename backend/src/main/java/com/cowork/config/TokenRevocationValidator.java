package com.cowork.config;

import com.cowork.dataaccess.enums.StaffStatus;
import com.cowork.dataaccess.repository.CustomerRepository;
import com.cowork.dataaccess.repository.StaffRepository;
import com.cowork.dto.Actor;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;

/**
 * Thu hồi token (authentication.md Prompt 3): token phát trước {@code tokens_valid_from} của tài khoản bị từ chối
 * (đổi / quên mật khẩu, đổi quyền), nhân viên bị khóa hoặc đã xóa thì từ chối ngay. Đổi lại mỗi request đọc database một lần.
 */
@Component
class TokenRevocationValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error REVOKED = new OAuth2Error("invalid_token", "Token đã bị thu hồi", null);

    private final CustomerRepository customers;
    private final StaffRepository staff;
    private final Clock clock;

    TokenRevocationValidator(CustomerRepository customers, StaffRepository staff, Clock clock) {
        this.customers = customers;
        this.staff = staff;
        this.clock = clock;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        return isValid(jwt) ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(REVOKED);
    }

    private boolean isValid(Jwt jwt) {
        String type = jwt.getClaimAsString("type");
        if (Actor.Type.GUEST.name().equals(type)) {
            return true;
        }
        Number uid = jwt.getClaim("uid");
        if (uid == null || jwt.getIssuedAt() == null) {
            return false;
        }
        LocalDateTime issuedAt = LocalDateTime.ofInstant(jwt.getIssuedAt(), clock.getZone());
        if (Actor.Type.STAFF.name().equals(type)) {
            return staff.findById(uid.longValue())
                    .filter(s -> s.getStatus() == StaffStatus.ACTIVE)
                    .filter(s -> s.getTokensValidFrom() == null || !issuedAt.isBefore(s.getTokensValidFrom()))
                    .isPresent();
        }
        return customers.findById(uid.longValue())
                .filter(c -> c.getTokensValidFrom() == null || !issuedAt.isBefore(c.getTokensValidFrom()))
                .isPresent();
    }
}
