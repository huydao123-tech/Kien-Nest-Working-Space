-- =====================================================================
-- Nâng cấp database ĐANG CÓ DỮ LIỆU lên bản hoàn thiện (36 → 40 bảng). Không xóa dữ liệu.
--
-- CÁCH CHẠY (pgAdmin 4, đăng nhập bằng postgres): chọn database working-space → Tools → Query Tool
--   → dán TOÀN BỘ file → Execute (F5). Chạy lại nhiều lần không lỗi.
-- Database tạo mới thì KHÔNG cần file này, chạy schema.sql rồi data.sql là đủ.
-- =====================================================================
BEGIN;

-- Giá theo ngày hiệu lực và ngày lễ
ALTER TABLE price_rule ADD COLUMN IF NOT EXISTS effective_from date NOT NULL DEFAULT '2000-01-01';
ALTER TABLE price_rule ADD COLUMN IF NOT EXISTS effective_to date;
ALTER TABLE price_rule DROP CONSTRAINT IF EXISTS ck_price_rule_day_type;
ALTER TABLE price_rule ADD CONSTRAINT ck_price_rule_day_type CHECK (day_type IN ('WEEKDAY', 'WEEKEND', 'HOLIDAY'));
ALTER TABLE price_rule DROP CONSTRAINT IF EXISTS ck_price_rule_effective;
ALTER TABLE price_rule ADD CONSTRAINT ck_price_rule_effective CHECK (effective_to IS NULL OR effective_to >= effective_from);
ALTER TABLE price_rule DROP CONSTRAINT IF EXISTS ex_price_rule_no_overlap;
ALTER TABLE price_rule ADD CONSTRAINT ex_price_rule_no_overlap EXCLUDE USING gist (
        resource_type_id WITH =,
        day_type WITH =,
        int4range(start_minute, end_minute) WITH &&,
        daterange(effective_from, effective_to, '[]') WITH &&
    );

-- Thu hồi token
ALTER TABLE customer ADD COLUMN IF NOT EXISTS tokens_valid_from timestamp(6);
ALTER TABLE staff ADD COLUMN IF NOT EXISTS tokens_valid_from timestamp(6);

-- Đơn và vị trí
ALTER TABLE space_resource ADD COLUMN IF NOT EXISTS needs_cleaning boolean NOT NULL DEFAULT false;
ALTER TABLE booking ADD COLUMN IF NOT EXISTS channel varchar(10) NOT NULL DEFAULT 'ONLINE';
ALTER TABLE booking DROP CONSTRAINT IF EXISTS ck_booking_channel;
ALTER TABLE booking ADD CONSTRAINT ck_booking_channel CHECK (channel IN ('ONLINE', 'WALK_IN'));
ALTER TABLE booking_charge DROP CONSTRAINT IF EXISTS ck_booking_charge_type;
ALTER TABLE booking_charge ADD CONSTRAINT ck_booking_charge_type CHECK (charge_type IN ('RENTAL', 'ADDON', 'EXTENSION', 'OVERSTAY_SURCHARGE',
                                                             'SERVICE', 'SWAP_DIFFERENCE', 'VOUCHER_DISCOUNT', 'MEMBERSHIP_DEDUCTION'));

-- Thanh toán tại quầy, mua gói thành viên
ALTER TABLE payment ALTER COLUMN booking_id DROP NOT NULL;
ALTER TABLE payment ADD COLUMN IF NOT EXISTS membership_pass_id bigint;
ALTER TABLE payment ADD COLUMN IF NOT EXISTS received_by bigint;
ALTER TABLE payment DROP CONSTRAINT IF EXISTS ck_payment_method;
ALTER TABLE payment ADD CONSTRAINT ck_payment_method CHECK (method IN ('VIETQR', 'E_WALLET', 'CARD', 'CASH', 'POS'));
ALTER TABLE payment DROP CONSTRAINT IF EXISTS ck_payment_target;
ALTER TABLE payment ADD CONSTRAINT ck_payment_target CHECK ((booking_id IS NULL) <> (membership_pass_id IS NULL));
ALTER TABLE payment DROP CONSTRAINT IF EXISTS fk_payment_membership_pass;
ALTER TABLE payment ADD CONSTRAINT fk_payment_membership_pass FOREIGN KEY (membership_pass_id) REFERENCES membership_pass (id);
ALTER TABLE payment DROP CONSTRAINT IF EXISTS fk_payment_received_by;
ALTER TABLE payment ADD CONSTRAINT fk_payment_received_by FOREIGN KEY (received_by) REFERENCES staff (id);
CREATE INDEX IF NOT EXISTS idx_payment_unsettled ON payment (created_at) WHERE status IN ('INITIATED', 'PENDING', 'UNCONFIRMED');
CREATE UNIQUE INDEX IF NOT EXISTS ux_payment_open_per_pass ON payment (membership_pass_id) WHERE status IN ('INITIATED', 'PENDING');
ALTER TABLE membership_pass DROP CONSTRAINT IF EXISTS ck_membership_pass_status;
ALTER TABLE membership_pass ADD CONSTRAINT ck_membership_pass_status CHECK (status IN ('PENDING_PAYMENT', 'ACTIVE', 'EXPIRED', 'USED_UP', 'CANCELLED'));

-- Hoàn tiền tự động
ALTER TABLE refund ADD COLUMN IF NOT EXISTS processing_at timestamp(6);
ALTER TABLE refund ADD COLUMN IF NOT EXISTS last_error varchar(500);
ALTER TABLE refund DROP CONSTRAINT IF EXISTS ck_refund_status;
ALTER TABLE refund ADD CONSTRAINT ck_refund_status CHECK (status IN ('REQUESTED', 'PROCESSING', 'REFUNDED', 'FAILED', 'CANCELLED'));

ALTER TABLE invoice_line DROP CONSTRAINT IF EXISTS ck_invoice_line_values;
ALTER TABLE invoice_line ADD CONSTRAINT ck_invoice_line_values CHECK (quantity > 0 AND amount = quantity * unit_price);

-- Dịch vụ, sự cố, đền bù
ALTER TABLE service_order ADD COLUMN IF NOT EXISTS reject_reason varchar(255);
ALTER TABLE ticket ADD COLUMN IF NOT EXISTS resolution varchar(500);
ALTER TABLE compensation ADD COLUMN IF NOT EXISTS status varchar(20) NOT NULL DEFAULT 'APPROVED';
ALTER TABLE compensation ADD COLUMN IF NOT EXISTS reason varchar(500);
ALTER TABLE compensation ADD COLUMN IF NOT EXISTS decided_at timestamp(6);
ALTER TABLE compensation DROP CONSTRAINT IF EXISTS ck_compensation_status;
ALTER TABLE compensation ADD CONSTRAINT ck_compensation_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED'));

-- Outbox thông báo
ALTER TABLE notification_job ALTER COLUMN customer_id DROP NOT NULL;
ALTER TABLE notification_job ADD COLUMN IF NOT EXISTS staff_id bigint;
ALTER TABLE notification_job ADD COLUMN IF NOT EXISTS message varchar(1000);
ALTER TABLE notification_job ADD COLUMN IF NOT EXISTS next_attempt_at timestamp(6);
-- Dòng hẹn giờ của bản cũ chưa có nội dung (ứng dụng cũ chưa gửi) → hủy để job gửi không gặp tin rỗng.
UPDATE notification_job SET status = 'CANCELLED' WHERE status = 'SCHEDULED' AND message IS NULL;
ALTER TABLE notification_job DROP CONSTRAINT IF EXISTS fk_notification_job_staff;
ALTER TABLE notification_job ADD CONSTRAINT fk_notification_job_staff FOREIGN KEY (staff_id) REFERENCES staff (id);
ALTER TABLE notification_job DROP CONSTRAINT IF EXISTS ck_notification_job_recipient;
ALTER TABLE notification_job ADD CONSTRAINT ck_notification_job_recipient CHECK ((customer_id IS NULL) <> (staff_id IS NULL));
ALTER TABLE notification_job DROP CONSTRAINT IF EXISTS ck_notification_job_type;
ALTER TABLE notification_job ADD CONSTRAINT ck_notification_job_type CHECK (type IN ('BOOKING_CONFIRMED', 'CHECK_IN_REMINDER', 'END_WARNING',
        'BOOKING_RELEASED', 'BOOKING_CANCELLED', 'BOOKING_CHANGED', 'REFUND', 'RESOURCE_MAINTENANCE', 'COMPENSATION',
        'SERVICE_ORDER', 'TICKET', 'MEMBERSHIP', 'STAFF_ALERT'));
CREATE UNIQUE INDEX IF NOT EXISTS ux_notification_job_reminder ON notification_job (booking_id, type, send_at)
    WHERE type = 'END_WARNING' OR (type = 'CHECK_IN_REMINDER' AND status = 'SCHEDULED');

-- ---------------------------------------------------------------------
-- 37. maintenance_window — bảo trì vị trí theo khoảng thời gian (FR-ADM-02)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS maintenance_window
(
    id          bigint       GENERATED BY DEFAULT AS IDENTITY,
    resource_id bigint       NOT NULL,
    start_at    timestamp(6) NOT NULL,
    end_at      timestamp(6) NOT NULL,
    reason      varchar(255) NOT NULL,
    created_by  bigint,
    created_at  timestamp(6) NOT NULL,
    CONSTRAINT pk_maintenance_window PRIMARY KEY (id),
    CONSTRAINT fk_maintenance_window_resource FOREIGN KEY (resource_id) REFERENCES space_resource (id) ON DELETE CASCADE,
    CONSTRAINT fk_maintenance_window_staff FOREIGN KEY (created_by) REFERENCES staff (id),
    CONSTRAINT ck_maintenance_window_period CHECK (end_at > start_at)
);

CREATE INDEX IF NOT EXISTS idx_maintenance_window_resource ON maintenance_window (resource_id, start_at);

-- ---------------------------------------------------------------------
-- 38. holiday — ngày lễ, tính giá theo dòng HOLIDAY của price_rule (FR-ADM-03)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS holiday
(
    id           bigint       GENERATED BY DEFAULT AS IDENTITY,
    holiday_date date         NOT NULL,
    name         varchar(100) NOT NULL,
    CONSTRAINT pk_holiday PRIMARY KEY (id),
    CONSTRAINT uq_holiday_date UNIQUE (holiday_date)
);

-- ---------------------------------------------------------------------
-- 39. system_setting — tham số sửa khi đang chạy, đè giá trị trong application.yml (FR-ADM-04)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS system_setting
(
    id            bigint       GENERATED BY DEFAULT AS IDENTITY,
    setting_key   varchar(50)  NOT NULL,
    setting_value varchar(100) NOT NULL,
    updated_by    bigint,
    updated_at    timestamp(6) NOT NULL,
    CONSTRAINT pk_system_setting PRIMARY KEY (id),
    CONSTRAINT uq_system_setting_key UNIQUE (setting_key),
    CONSTRAINT fk_system_setting_staff FOREIGN KEY (updated_by) REFERENCES staff (id)
);

-- ---------------------------------------------------------------------
-- 40. wifi_credential — tài khoản Wi-Fi cấp theo đơn (FR-CHK-02, FR-CHK-08)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS wifi_credential
(
    id         bigint       GENERATED BY DEFAULT AS IDENTITY,
    booking_id bigint       NOT NULL,
    username   varchar(50)  NOT NULL,
    password   varchar(50)  NOT NULL,
    granted_at timestamp(6) NOT NULL,
    revoked_at timestamp(6),
    CONSTRAINT pk_wifi_credential PRIMARY KEY (id),
    CONSTRAINT fk_wifi_credential_booking FOREIGN KEY (booking_id) REFERENCES booking (id),
    CONSTRAINT uq_wifi_credential_booking UNIQUE (booking_id),
    CONSTRAINT uq_wifi_credential_username UNIQUE (username)
);

GRANT SELECT, INSERT, UPDATE, DELETE, TRUNCATE ON ALL TABLES IN SCHEMA public TO cowork;

COMMIT;
