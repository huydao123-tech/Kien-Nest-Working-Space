# SPEC: Check-in / gia hạn / check-out

| Mục | Nội dung |
|---|---|
| Loại | Tính năng mới |
| Liên kết | ticket-request/check-in-out.md Prompt 1 · UC07, UC08, UC09 · FR-CHK-01..08 · BR-06, BR-07, BR-17 |
| Người viết | huydao123-tech (code và spec do AI viết) |
| Ngày | 2026-11-23 |

---

## 1. Mục tiêu (Goal)

Khách tự quét ở cửa hoặc nhờ quầy; đúng chi nhánh, đúng lúc. Có Wi-Fi theo đơn, tự gia hạn, trả khoản phát sinh online; ra về thì thu hồi Wi-Fi và báo dọn.

Đã xử lý: `ticket-request/check-in-out.md` **Prompt 1** (xong). Prompt do AI viết theo yêu cầu "điền cả prompt vào các file ticket request" của người dùng trong chat, trạng thái để `open` cho người dùng tự chuyển. Không hỏi lại câu nào.

### 1.1. Bug (chỉ điền nếu là sửa lỗi)

Không có — đây là tính năng mới.

### 1.2. Ngoài phạm vi (Out of scope)

- Thiết bị cửa / Wi-Fi thật (`LoggingAccessGateway` ghi log).
- Chế độ offline tại quầy (NFR-05).

## 2. Context — code hiện tại liên quan

### 2.1. Luồng hiện tại

```
POST /api/kiosk/check-ins | /api/check-ins | /api/bookings/{id}/check-in → BookingService.doCheckIn → AccessService.grant → (sau commit) AccessGateway
GET /api/bookings/{id}/extension-quote, POST …/extend → BookingService.extensionOf
POST …check-out → doCheckOut → ServiceOrderService.closeForCheckOut → AccessService.revoke → InvoiceService.sync
```

### 2.2. File sẽ phải sửa / tạo

| File | Sửa hay tạo mới | Sửa cái gì |
|---|---|---|
| `BookingService`, `BookingController`, `BookingRepository` | Sửa | Kiosk, theo id, báo giá gia hạn, `existsSeated` |
| `AccessService`, `AccessGateway`, `LoggingAccessGateway`, `AfterCommit`, `WifiCredential` | Tạo | Cửa, Wi-Fi |
| `SpaceResource`, `ResourceService` | Sửa | Cần dọn dẹp |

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
| `wifi_credential` | Tạo bảng | `booking_id` (unique), `username` (unique), `password`, `granted_at`, `revoked_at` | | | | |
| `space_resource` | Thêm cột | `needs_cleaning` | `boolean` | Không | `false` | |

### 3.2. SQL

Tài khoản: `postgres`. Chạy **một lần** cả file `backend/db/upgrade-hoan-thien.sql` (dùng chung cho mọi ticket đợt này, chạy lại không lỗi, không xóa dữ liệu) trong pgAdmin trên database `working-space`. Đã kiểm tra: database cũ chạy file này có cấu trúc giống hệt database tạo mới bằng `schema.sql`. Phần liên quan ticket này:

```sql
ALTER TABLE space_resource ADD COLUMN IF NOT EXISTS needs_cleaning boolean NOT NULL DEFAULT false;
CREATE TABLE IF NOT EXISTS wifi_credential (...);
```

### 3.3. Dữ liệu cũ

Vị trí cũ = đã sạch. Khách đang ngồi lúc nâng cấp không có Wi-Fi theo đơn, check-out bỏ qua bước thu hồi.

### 3.4. Entity / DTO cần cập nhật

| Lớp | Field mới | Kiểu |
|---|---|---|
| `WifiCredential` | entity mới | — |
| `SpaceResource` | `needsCleaning` | `boolean` |

---

## 4. API Contract

### `POST /api/kiosk/check-ins`, `/api/kiosk/check-outs` `{qrToken, branchId}` — công khai
### `POST /api/bookings/{id}/check-in`, `/check-out` — LT, QL, AD
### `GET /api/bookings/{id}/extension-quote?newEndAt=`, `POST /api/bookings/{id}/extend` — thêm KH và khách vãng lai của đơn
### `GET /api/bookings/{id}/wifi`; `POST /api/resources/{id}/cleaned` — mọi nhân viên

**Lỗi**

| HTTP | `code` | Khi nào |
|---|---|---|
| 422 | `WRONG_BRANCH` | Quét ở chi nhánh khác |
| 409 | `RESOURCE_STILL_OCCUPIED` | Khách trước chưa ra |
| 422 | `OUTSIDE_OPENING_HOURS` | Gia hạn quá giờ đóng cửa |
| 409 | `EXTENSION_UNAVAILABLE`, `RESOURCE_UNDER_MAINTENANCE` | Không gia hạn được |

---

## 5. Logic Flow — các bước xử lý

1. Check-in: CONFIRMED, trong cửa sổ 15 phút, không ai đang ngồi ở vị trí → CHECKED_IN, cấp Wi-Fi, mở cửa sau commit.
2. Gia hạn: kiểm giờ mở cửa, khóa vị trí, kiểm trống và lịch bảo trì, thêm khoản EXTENSION vào khoản nợ.
3. Check-out: phụ phí quá giờ, đóng món đang gọi (đang làm → tính tiền, chưa nhận → hủy), vị trí cần dọn, thu hồi Wi-Fi, cập nhật biên lai.

### 5.1. Quy tắc nghiệp vụ / công thức

| Quy tắc | Công thức | Ví dụ |
|---|---|---|
| Gia hạn | Giá theo block của đoạn thêm | Hot Desk 11:00–12:00 = 50.000 |

### 5.2. Transaction và đồng thời

Lệnh sang thiết bị chạy sau commit; thiết bị lỗi chỉ ghi log, không hỏng check-in.

---

## 6. Edge Cases — mục quan trọng nhất

| # | Tình huống | Kết quả mong đợi | Dữ liệu sau đó |
|---|---|---|---|
| E1 | Kiosk chi nhánh khác | `422 WRONG_BRANCH` | Không đổi |
| E2 | Khách trước chưa ra | `409 RESOURCE_STILL_OCCUPIED` | Không đổi |
| E3 | Gia hạn quá 22:00 | `422 OUTSIDE_OPENING_HOURS` | Không đổi |
| E4 | Gia hạn rồi trả online | Hết nợ | payment SUCCEEDED |
| E5 | Check-out hết nợ | COMPLETED, vị trí cần dọn, Wi-Fi thu hồi | — |
| E6 | Check-out còn nợ | CHECKED_OUT, trả xong mới COMPLETED | — |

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
| `StayIntegrationTest.guestChecksInAtKioskExtendsPaysOnlineAndLeaves` | Integration | E1, E3, E4, E5 |
| `StayIntegrationTest.nextGuestWaitsUntilPreviousOneLeaves` | Integration | E2 |
| `StayIntegrationTest.firstDrinkIsFreeAndDeliveredItemsAreCharged` | Integration | E6 |
| `BookingServiceTest` (080–115, cũ) | Unit | quy tắc cửa sổ, gia hạn, phụ phí |

### 7.2. Kiểm tra tay

```bash
Mở http://localhost:8080/#/kiosk và dán nội dung mã QR
```

Tài khoản mẫu: mật khẩu `Cowork@123`.

---

## 8. Sau khi AI làm xong — tự đánh giá spec

| Câu hỏi | Trả lời |
|---|---|
| Code chạy đúng ngay lần đầu? | Không hoàn toàn: có lỗi biên dịch và test lệch chữ ký khi sửa hàng loạt, đã sửa trước khi báo xong. |
| Phải chat lại mấy lần để sửa? | 0. |
| AI làm sai ở đâu? | Không còn lỗi đã biết. |
| Spec bị hở ở mục nào (thiếu edge case, mơ hồ, thiếu tên file...)? | AI tự quyết: kiosk công khai vì QR 256 bit là bằng chứng sở hữu; vị trí cần dọn vẫn nhận check-in (quầy tự điều phối); tiền gia hạn cộng vào khoản nợ thay vì bắt trả trước. |
| Lần sau cần bổ sung gì vào template? | Không có. |

---

## Checklist

- [x] Mục 2 có tên file và tên hàm thật, đã mở code ra kiểm tra.
- [x] Mục 3 ghi đủ kiểu dữ liệu, null, mặc định, dữ liệu cũ.
- [x] Mục 5 không có câu kiểu "xử lý cho phù hợp" hay "kiểm tra hợp lệ" mà không nói kiểm tra cái gì.
- [x] Mục 6 có các tình huống chính của ticket: quyền, sai trạng thái, biên, đồng thời, lỗi giữa chừng.
- [x] Mỗi edge case có kết quả cụ thể.
- [x] Đã ghi mục "Ngoài phạm vi" và "File không được đụng".
