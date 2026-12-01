# SPEC: Lịch bảo trì, ngày lễ và giá theo ngày hiệu lực, tham số khi đang chạy

| Mục | Nội dung |
|---|---|
| Loại | Tính năng mới |
| Liên kết | ticket-request/quan-tri.md Prompt 1 · UC17, UC19, UC20 · FR-ADM-02..04 · BR-03, BR-04, BR-09, BR-19 |
| Người viết | huydao123-tech (code và spec do AI viết) |
| Ngày | 2026-11-23 |

---

## 1. Mục tiêu (Goal)

Quản lý hẹn bảo trì theo khoảng thời gian, đặt giá theo ngày hiệu lực và ngày lễ, sửa tham số mà không khởi động lại.

Đã xử lý: `ticket-request/quan-tri.md` **Prompt 1** (xong). Prompt do AI viết theo yêu cầu "điền cả prompt vào các file ticket request" của người dùng trong chat, trạng thái để `open` cho người dùng tự chuyển. Không hỏi lại câu nào.

### 1.1. Bug (chỉ điền nếu là sửa lỗi)

Không có — đây là tính năng mới.

### 1.2. Ngoài phạm vi (Out of scope)

- Sửa kích thước block (bảng giá lưu theo block).
- Tham số riêng từng chi nhánh.

## 2. Context — code hiện tại liên quan

### 2.1. Luồng hiện tại

```
POST /api/admin/maintenance-windows → MaintenanceService.create; BookingService.hold/extend/reschedule, RelocationService → ResourceService.requireNoMaintenance
PricingService.quote → HolidayRepository + PriceRule.effectiveFrom/To
PUT /api/admin/settings/{key} → SettingService.update → BookingProperties / PricingProperties
```

### 2.2. File sẽ phải sửa / tạo

| File | Sửa hay tạo mới | Sửa cái gì |
|---|---|---|
| `MaintenanceService`, `HolidayService`, `SettingService`, `SystemController`, `dto/AdminDtos` | Tạo | Như mục 5 |
| `MaintenanceWindow`, `Holiday`, `SystemSetting` | Tạo | Entity |
| `BookingProperties`, `PricingProperties` | Sửa | record → class có setter |
| `PricingService`, `CatalogService`, `AvailabilityService` | Sửa | Ngày lễ, hiệu lực, bảo trì, nhật ký bảng giá |

### 2.3. File KHÔNG được đụng vào

- `docs/SRS.md`, `docs/use-cases.md`, `ticket-response/AI-response-template.md`, `docs/lo-trinh-devsecops.md`, `result.md`, `.claude/CLAUDE.md`.
- Database thật của người dùng (`working-space`).

### 2.4. Quy ước code phải theo

- Quy tắc nghiệp vụ ở service, controller không dùng repository, service không biết HTTP (người gọi truyền qua `Actor`).
- Đổi trạng thái đơn qua `BookingService.changeStatus`; khóa dòng vị trí trước khi kiểm tra trùng (BR-01); thời gian `LocalDateTime.now(clock)`; tiền `Money`.
- Không thêm thư viện backend, không Lombok.

---

## 3. Data Model Change — thay đổi database

### 3.1. Thay đổi bảng

| Bảng | Thay đổi | Cột | Kiểu | Null? | Mặc định | Ghi chú |
|---|---|---|---|---|---|---|
| `maintenance_window`, `holiday`, `system_setting` | Tạo bảng | xem `schema.sql` 37–39 | | | | |
| `price_rule` | Thêm cột | `effective_from`, `effective_to` | `date` | Không / Có | `2000-01-01` / NULL | EXCLUDE thêm `daterange` |
| `price_rule` | Sửa CHECK | `day_type` | | | | thêm `HOLIDAY` |

### 3.2. SQL

Tài khoản: `postgres`. Chạy **một lần** cả file `backend/db/upgrade-hoan-thien.sql` (dùng chung cho mọi ticket đợt này, chạy lại không lỗi, không xóa dữ liệu) trong pgAdmin trên database `working-space`. Đã kiểm tra: database cũ chạy file này có cấu trúc giống hệt database tạo mới bằng `schema.sql`. Phần liên quan ticket này:

```sql
ALTER TABLE price_rule ADD COLUMN IF NOT EXISTS effective_from date NOT NULL DEFAULT '2000-01-01';
ALTER TABLE price_rule ADD COLUMN IF NOT EXISTS effective_to date;
CREATE TABLE IF NOT EXISTS maintenance_window (...);
CREATE TABLE IF NOT EXISTS holiday (...);
CREATE TABLE IF NOT EXISTS system_setting (...);
```

### 3.3. Dữ liệu cũ

Mức giá cũ áp dụng mọi ngày như trước. Chưa có ngày lễ, chưa có tham số bị sửa.

### 3.4. Entity / DTO cần cập nhật

| Lớp | Field mới | Kiểu |
|---|---|---|
| `MaintenanceWindow`, `Holiday`, `SystemSetting` | entity mới | — |
| `PriceRule` | `effectiveFrom`, `effectiveTo` | `LocalDate` |

---

## 4. API Contract

### `GET/POST /api/admin/maintenance-windows`, `DELETE …/{id}` — xem: mọi nhân viên; sửa: KT, QL, AD
### `GET/POST /api/admin/holidays`, `DELETE …/{id}` — sửa: QL, AD
### `GET /api/admin/settings` — QL, AD; `PUT /api/admin/settings/{key}` `{value}` — AD
### `/api/admin/price-rules` thêm `effectiveFrom`, `effectiveTo`, `dayType: HOLIDAY`

**Lỗi**: `409 RESOURCE_UNDER_MAINTENANCE`, `409 HOLIDAY_ALREADY_EXISTS`, `409 PRICE_RULE_OVERLAP`, `422 INVALID_SETTING`, `422 INVALID_TIME_RANGE`, `404 NOT_FOUND`.

---

## 5. Logic Flow — các bước xử lý

1. Lịch bảo trì: khóa vị trí → ghi → nhắn khách các đơn CONFIRMED giao khoảng đó.
2. Giá: ngày lễ lấy mức HOLIDAY, chưa có thì lấy giá cuối tuần; chỉ xét mức còn hiệu lực vào **ngày sử dụng**.
3. Tham số: kiểm giới hạn → lưu + nhật ký → áp dụng ngay; server khác nhận sau tối đa 30 giây.

### 5.1. Quy tắc nghiệp vụ / công thức

| Quy tắc | Công thức | Ví dụ |
|---|---|---|
| Ngày lễ | HOLIDAY → nếu không có thì WEEKEND | Hot Desk 1 giờ: cuối tuần 36.000, có giá lễ 40.000/block → 80.000 |

### 5.2. Transaction và đồng thời

Đơn đã tạo giữ nguyên giá (BR-19) vì tiền lưu ở `booking_charge`.

---

## 6. Edge Cases — mục quan trọng nhất

| # | Tình huống | Kết quả mong đợi | Dữ liệu sau đó |
|---|---|---|---|
| E1 | Đặt giao khoảng bảo trì | `409` | Không đổi |
| E2 | Đặt ngay sau khoảng bảo trì | 201 | — |
| E3 | Xóa lịch rồi đặt lại | 201 | — |
| E4 | Trùng ngày lễ | `409` | Không đổi |
| E5 | Hai mức giá khác ngày hiệu lực | Đều lưu được | — |
| E6 | Chồng cùng ngày hiệu lực | `409 PRICE_RULE_OVERLAP` | Không đổi |
| E7 | Giữ chỗ 11 phút / chữ | `422 INVALID_SETTING` | Không đổi |
| E8 | Quản lý sửa tham số | `403` | Không đổi |
| E9 | Sửa giữ chỗ 5 phút | Đơn mới hết hạn sau 5 phút | — |

Lỗi giữa chừng: Spring `@Transactional` rollback toàn bộ, trả `500` (không có code riêng để test).

---

## 7. Tiêu chí hoàn thành (Acceptance Criteria)

- [x] Edge case ở mục 6 có test ở mục 7.1 (dòng nào chỉ thử tay hoặc chưa thử thì ghi rõ).
- [x] `mvn clean test`: `Tests run: 721, Failures: 0, Errors: 0, Skipped: 0` (H2). Chạy thêm toàn bộ integration test trên PostgreSQL 18 thật (cụm tạm, `schema.sql` mới, `ddl-auto: validate`, user `cowork`): `Tests run: 61, Failures: 0, Errors: 0`.
- [x] Chạy lại SQL ở mục 3.2 hai lần không lỗi.
- [x] Không sửa hành vi ngoài danh sách ở mục 2.2 (thêm: sắp lại thứ tự import ở một số file Java, cập nhật test cũ theo chữ ký hàm mới) và các tài liệu `README.md`, `backend/README.md`, `docs/database.md`, `backend/db/*`.
- [x] Đúng quy ước ở mục 2.4.
- [x] Đã cập nhật `checklist-use-case.md`.

### 7.1. Test cần viết

| Test | Loại | Kiểm tra edge case |
|---|---|---|
| `ManagementIntegrationTest.maintenanceWindowBlocksBookingOnlyInsideTheWindow` | Integration | E1–E3 |
| `ManagementIntegrationTest.holidayUsesWeekendPriceUntilHolidayPriceIsSet` | Integration | E4–E6 |
| `ManagementIntegrationTest.adminChangesHoldDurationWithoutRestart` | Integration | E7–E9 |

### 7.2. Kiểm tra tay

```bash
Trang nhân viên → Tham số (admin@cowork.example)
```

Tài khoản mẫu: mật khẩu `Cowork@123`.

---

## 8. Sau khi AI làm xong — tự đánh giá spec

| Câu hỏi | Trả lời |
|---|---|
| Code chạy đúng ngay lần đầu? | Không hoàn toàn: có lỗi biên dịch và test lệch chữ ký khi sửa hàng loạt, đã sửa trước khi báo xong. |
| Phải chat lại mấy lần để sửa? | 0. |
| AI làm sai ở đâu? | Không còn lỗi đã biết. |
| Spec bị hở ở mục nào (thiếu edge case, mơ hồ, thiếu tên file...)? | AI tự quyết: giá theo ngày **sử dụng** (BR-04 ghi "tại thời điểm đặt": với cùng một ngày sử dụng hai cách cho cùng kết quả trừ khi bảng giá đổi giữa chừng — cần khách xác nhận); tham số dùng chung mọi chi nhánh, chỉ ADMIN sửa. `BookingProperties`, `PricingProperties` không còn là record (khác mô tả ở CLAUDE.md B3.4). |
| Lần sau cần bổ sung gì vào template? | Không có. |

---

## Checklist

- [x] Mục 2 có tên file và tên hàm thật, đã mở code ra kiểm tra.
- [x] Mục 3 ghi đủ kiểu dữ liệu, null, mặc định, dữ liệu cũ.
- [x] Mục 5 không có câu kiểu "xử lý cho phù hợp" hay "kiểm tra hợp lệ" mà không nói kiểm tra cái gì.
- [x] Mục 6 có các tình huống chính của ticket: quyền, sai trạng thái, biên, đồng thời, lỗi giữa chừng.
- [x] Mỗi edge case có kết quả cụ thể.
- [x] Đã ghi mục "Ngoài phạm vi" và "File không được đụng".
