# SPEC: Mua gói thành viên online và tại quầy

| Mục | Nội dung |
|---|---|
| Loại | Tính năng mới |
| Liên kết | ticket-request/membership.md Prompt 2 · UC05, UC21 · FR-PROMO-02 · BR-13 |
| Người viết | huydao123-tech (code và spec do AI viết) |
| Ngày | 2026-11-23 |

---

## 1. Mục tiêu (Goal)

Khách mua gói online, trả xong gói mới dùng được và mới tính hạn. Lễ tân bán gói tại quầy, kích hoạt ngay.

Đã xử lý: `ticket-request/membership.md` **Prompt 2** (xong). Prompt do AI viết theo yêu cầu "điền cả prompt vào các file ticket request" của người dùng trong chat, trạng thái để `open` cho người dùng tự chuyển. Không hỏi lại câu nào.

### 1.1. Bug (chỉ điền nếu là sửa lỗi)

Không có — đây là tính năng mới.

### 1.2. Ngoài phạm vi (Out of scope)

- Không hoàn gói đã mua. Không tự gia hạn. `membership.md` Prompt 1 (close, trống) không xử lý.

## 2. Context — code hiện tại liên quan

### 2.1. Luồng hiện tại

```
POST /api/me/memberships → MembershipController.buy → MembershipService.order (PENDING_PAYMENT)
  → PaymentService.initiateForPass → cổng
Webhook / đối soát → PaymentService.applyResult → MembershipService.activate
POST /api/customers/{id}/memberships → CounterPaymentService.sellPass
```

### 2.2. File sẽ phải sửa / tạo

| File | Sửa hay tạo mới | Sửa cái gì |
|---|---|---|
| `MembershipService` | Sửa | `listOnSale`, `order`, `activate`, `pass` |
| `PaymentService`, `CounterPaymentService`, `MembershipController` | Sửa / tạo | Giao dịch cho gói |
| `Payment` | Sửa | `booking` cho phép rỗng, thêm `membershipPass`, `receivedBy` |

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
| `payment` | Sửa cột | `booking_id` | `bigint` | Có | NULL | Đúng một trong `booking_id`, `membership_pass_id` có giá trị (`ck_payment_target`) |
| `payment` | Thêm cột | `membership_pass_id`, `received_by` | `bigint` | Có | NULL | FK |
| `membership_pass` | Sửa CHECK | `status` | | | | thêm `PENDING_PAYMENT`, `CANCELLED` |

### 3.2. SQL

Tài khoản: `postgres`. Chạy **một lần** cả file `backend/db/upgrade-hoan-thien.sql` (dùng chung cho mọi ticket đợt này, chạy lại không lỗi, không xóa dữ liệu) trong pgAdmin trên database `working-space`. Đã kiểm tra: database cũ chạy file này có cấu trúc giống hệt database tạo mới bằng `schema.sql`. Phần liên quan ticket này:

```sql
ALTER TABLE payment ALTER COLUMN booking_id DROP NOT NULL;
ALTER TABLE payment ADD COLUMN IF NOT EXISTS membership_pass_id bigint;
ALTER TABLE payment ADD COLUMN IF NOT EXISTS received_by bigint;
```

### 3.3. Dữ liệu cũ

Giao dịch cũ đều có `booking_id` nên thỏa ràng buộc mới.

### 3.4. Entity / DTO cần cập nhật

| Lớp | Field mới | Kiểu |
|---|---|---|
| `Payment` | `membershipPass`, `receivedBy` | `MembershipPass`, `Staff` |

---

## 4. API Contract

### `GET /api/membership-plans` — công khai
### `POST /api/me/memberships` `{planId, method}` — KH → `201` giao dịch
### `POST /api/me/memberships/{passId}/payments` `{method}` — KH, trả lại gói đang chờ
### `POST /api/customers/{id}/memberships` `{planId, method: CASH|POS}` — LT, QL, AD

**Lỗi**

| HTTP | `code` | Khi nào |
|---|---|---|
| 404 | `NOT_FOUND` | Gói / khách không tồn tại, hoặc gói của người khác |
| 409 | `MEMBERSHIP_PLAN_STOPPED` | Gói ngưng bán |
| 409 | `MEMBERSHIP_NOT_PAYABLE` | Gói không còn chờ thanh toán |
| 422 | `INVALID_PAYMENT_METHOD` | Sai hình thức |

---

## 5. Logic Flow — các bước xử lý

1. Tạo `membership_pass` PENDING_PAYMENT (không trừ giờ được).
2. Mở giao dịch gắn `membership_pass_id`.
3. Có tiền → khóa gói, ACTIVE, `purchased_at = now`, `expires_at = now + valid_days`, báo khách. Đã ACTIVE thì bỏ qua.
4. Tại quầy: giao dịch SUCCEEDED ngay, ghi người thu và nhật ký, kích hoạt cùng transaction.

### 5.1. Quy tắc nghiệp vụ / công thức

| Quy tắc | Công thức | Ví dụ |
|---|---|---|
| Hạn dùng | `kích hoạt + valid_days` | Trả 19/01 07:00, gói 30 ngày → 18/02 07:00 |

### 5.2. Transaction và đồng thời

Mua: hai transaction (tạo gói, tạo giao dịch). Cổng lỗi thì gói nằm lại PENDING_PAYMENT, khách bấm trả lại trong hồ sơ.

---

## 6. Edge Cases — mục quan trọng nhất

| # | Tình huống | Kết quả mong đợi | Dữ liệu sau đó |
|---|---|---|---|
| E1 | Chưa trả tiền | Số phút dùng được = 0 | PENDING_PAYMENT |
| E2 | Trả xong, webhook trùng | Kích hoạt một lần | ACTIVE |
| E3 | Trả lại gói đang chờ | Dùng lại giao dịch cũ | 1 giao dịch |
| E4 | Webhook mất | Đối soát kích hoạt | ACTIVE |
| E5 | Bán tại quầy | Dùng được ngay | ACTIVE, payment SUCCEEDED |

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
| `ManagementIntegrationTest.customerBuysMembershipAndItActivatesOnlyAfterPayment` | Integration | E1, E2, E3, E5 |
| Chạy tay trên PostgreSQL tạm: mua gói, mất webhook, gói tự ACTIVE sau khoảng 2,5 phút | Tay | E4 |

### 7.2. Kiểm tra tay

```bash
curl localhost:8080/api/membership-plans
```

Tài khoản mẫu: mật khẩu `Cowork@123`.

---

## 8. Sau khi AI làm xong — tự đánh giá spec

| Câu hỏi | Trả lời |
|---|---|
| Code chạy đúng ngay lần đầu? | Không hoàn toàn: có lỗi biên dịch và test lệch chữ ký khi sửa hàng loạt, đã sửa trước khi báo xong. |
| Phải chat lại mấy lần để sửa? | 0. |
| AI làm sai ở đâu? | Không còn lỗi đã biết. |
| Spec bị hở ở mục nào (thiếu edge case, mơ hồ, thiếu tên file...)? | AI tự quyết: hạn tính từ lúc kích hoạt; gói dùng được ở mọi chi nhánh nên doanh thu bán gói không tách theo chi nhánh. Gói chờ thanh toán không tự xóa. |
| Lần sau cần bổ sung gì vào template? | Không có. |

---

## Checklist

- [x] Mục 2 có tên file và tên hàm thật, đã mở code ra kiểm tra.
- [x] Mục 3 ghi đủ kiểu dữ liệu, null, mặc định, dữ liệu cũ.
- [x] Mục 5 không có câu kiểu "xử lý cho phù hợp" hay "kiểm tra hợp lệ" mà không nói kiểm tra cái gì.
- [x] Mục 6 có các tình huống chính của ticket: quyền, sai trạng thái, biên, đồng thời, lỗi giữa chừng.
- [x] Mỗi edge case có kết quả cụ thể.
- [x] Đã ghi mục "Ngoài phạm vi" và "File không được đụng".
