# SPEC: Thanh toán an toàn: cổng ngoài transaction, đối soát, hoàn tiền tự động, thu tại quầy, biên lai

| Mục | Nội dung |
|---|---|
| Loại | Tính năng mới |
| Liên kết | ticket-request/thanh-toan.md Prompt 1 · UC04, UC16, UC25 · FR-PAY-02, FR-PAY-04, FR-PAY-06..09 · BR-11 |
| Người viết | huydao123-tech (code và spec do AI viết) |
| Ngày | 2026-11-23 |

---

## 1. Mục tiêu (Goal)

Không gọi cổng trong transaction. Webhook mất thì hệ thống tự hỏi lại. Hoàn tiền tự động, không hoàn hai lần, lỗi thì báo quản lý. Tiền về trễ thì khách chọn chỗ khác hoặc được hoàn. Lễ tân thu tiền mặt / POS. Đơn có biên lai.

Đã xử lý: `ticket-request/thanh-toan.md` **Prompt 1** (xong). Prompt do AI viết theo yêu cầu "điền cả prompt vào các file ticket request" của người dùng trong chat, trạng thái để `open` cho người dùng tự chuyển. Không hỏi lại câu nào.

### 1.1. Bug (chỉ điền nếu là sửa lỗi)

Không có — đây là tính năng mới.

### 1.2. Ngoài phạm vi (Out of scope)

- Cổng thật (VNPay / MoMo / PayOS): cần tài khoản merchant.
- Hóa đơn điện tử qua nhà cung cấp được cấp phép.

## 2. Context — code hiện tại liên quan

### 2.1. Luồng hiện tại

```
POST /api/bookings/{id}/payments → PaymentService.initiate: tx1 ghi INITIATED → gateway.createCheckout → tx2 PENDING
IntegrationJobs.reconcilePayments (60s) → PaymentService.reconcile: đọc khóa → gateway.query → tx áp dụng
IntegrationJobs.processRefunds (60s) → RefundProcessingService: begin (tx) → gateway.refund → succeed / fail (tx)
POST /api/bookings/{id}/relocate → RelocationService.relocate
POST /api/bookings/{id}/counter-payments → CounterPaymentService.collect
```

### 2.2. File sẽ phải sửa / tạo

| File | Sửa hay tạo mới | Sửa cái gì |
|---|---|---|
| `PaymentService`, `PaymentGateway`, `SandboxPaymentGateway`, `SandboxPaymentController` | Sửa | 3 bước, hỏi kết quả, hoàn, giả lập mất webhook |
| `RefundService`, `RefundProcessingService` | Sửa / tạo | Hoàn tự động |
| `CounterPaymentService`, `InvoiceService`, `RelocationService` | Tạo | Thu tại quầy, biên lai, chọn chỗ khác |
| `BookingService` | Sửa | Tiền về trễ, khoản phát sinh, tiền không khớp |
| `config/PaymentProperties`, `dto/PaymentDtos` | Tạo | Tham số, DTO |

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
| `refund` | Thêm cột | `processing_at`, `last_error` | `timestamp(6)`, `varchar(500)` | Có | NULL | CHECK thêm `PROCESSING`, `CANCELLED` |
| `payment` | Sửa CHECK | `method` | | | | thêm `CASH`, `POS` |
| `invoice_line` | Sửa CHECK | `ck_invoice_line_values` | | | | cho phép dòng giảm trừ âm, `amount = quantity × unit_price` |

### 3.2. SQL

Tài khoản: `postgres`. Chạy **một lần** cả file `backend/db/upgrade-hoan-thien.sql` (dùng chung cho mọi ticket đợt này, chạy lại không lỗi, không xóa dữ liệu) trong pgAdmin trên database `working-space`. Đã kiểm tra: database cũ chạy file này có cấu trúc giống hệt database tạo mới bằng `schema.sql`. Phần liên quan ticket này:

```sql
ALTER TABLE refund ADD COLUMN IF NOT EXISTS processing_at timestamp(6);
ALTER TABLE refund ADD COLUMN IF NOT EXISTS last_error varchar(500);
```

### 3.3. Dữ liệu cũ

Yêu cầu hoàn REQUESTED đang có (giao dịch qua cổng) sẽ được job hoàn tự động sau khi nâng cấp.

### 3.4. Entity / DTO cần cập nhật

| Lớp | Field mới | Kiểu |
|---|---|---|
| `Refund` | `processingAt`, `lastError` | `LocalDateTime`, `String` |

---

## 4. API Contract

### `POST /api/bookings/{id}/payments` — thêm: trả khoản phát sinh của đơn CONFIRMED / CHECKED_IN / OVERSTAY / CHECKED_OUT
### `POST /api/bookings/{id}/counter-payments` `{method: CASH|POS, amount}` — LT, QL, AD
### `GET /api/bookings/{id}/alternatives?untilAt=`, `POST /api/bookings/{id}/relocate` `{resourceId}` — KH, khách vãng lai của đơn, LT, QL, AD
### `GET /api/bookings/{id}/invoice` — như xem đơn
### `POST /api/refunds/{id}/retry` — QL, AD
### `POST /api/payments/sandbox/{txn}/complete?webhook=false` — giả lập mất webhook

**Lỗi**

| HTTP | `code` | Khi nào |
|---|---|---|
| 409 | `BOOKING_NOT_PAYABLE` | Không có khoản cần trả |
| 409 | `SLOT_UNAVAILABLE`, `REFUND_IN_PROGRESS` | Chọn chỗ khác nhưng chỗ đã có người / tiền đang hoàn |
| 422 | `AMOUNT_MISMATCH`, `NOTHING_TO_PAY`, `INVALID_PAYMENT_METHOD` | Thu tại quầy |
| 422 | `RELOCATE_NOT_ALLOWED` | Khác loại chỗ |
| 422 | `INVALID_REFUND_STATE` | Hoàn tay / thử lại sai trạng thái |

---

## 5. Logic Flow — các bước xử lý

1. Mở giao dịch: tìm giao dịch đang mở đúng số tiền; INITIATED thì gọi lại cổng với **đúng khóa cũ**.
2. Đối soát giao dịch quá 2 phút: PAID → áp dụng như webhook; FAILED → thất bại; PENDING → UNCONFIRMED; UNKNOWN quá 24 giờ → thất bại.
3. Hoàn: REQUESTED → PROCESSING (đếm lần) → gọi cổng khóa `refund-{id}` → REFUNDED, hoặc về REQUESTED; lần 5 → FAILED + báo quản lý. PROCESSING kẹt quá 5 phút thì gửi lại cùng khóa.
4. Số hoàn chia vào các giao dịch đã trả, mới nhất trước, không quá số đã trả.
5. Tiền về trễ: chỗ còn trống → CONFIRMED; bị chiếm → REFUND_PENDING, khách chọn chỗ cùng loại trong 30 phút, hết hạn tự hoàn; khung giờ đã qua hoặc đơn có voucher / gói → hoàn ngay.
6. Tiền không khớp khoản nào → luôn hoàn lại (trước đây bỏ qua).

### 5.1. Quy tắc nghiệp vụ / công thức

| Quy tắc | Công thức | Ví dụ |
|---|---|---|
| Chia số hoàn | Mới nhất trước | Trả 100.000 + 40.000, hoàn 140.000 → 40.000 và 100.000 |

### 5.2. Transaction và đồng thời

Webhook và đối soát cùng lúc: `@Version` của `payment` cho một bên thắng. Hoàn: khóa dòng `refund`. Bấm trả hai lần: dùng lại giao dịch; PostgreSQL còn chỉ mục một giao dịch mở mỗi đơn.

---

## 6. Edge Cases — mục quan trọng nhất

| # | Tình huống | Kết quả mong đợi | Dữ liệu sau đó |
|---|---|---|---|
| E1 | Webhook mất | Đối soát → CONFIRMED | payment SUCCEEDED |
| E2 | Đối soát chạy hai lần | Không đổi thêm | — |
| E3 | Cổng lỗi khi mở giao dịch | Nằm lại INITIATED, lần sau cùng khóa | 1 giao dịch |
| E4 | Cổng báo sai số tiền | `AMOUNT_MISMATCH`, không xác nhận | PENDING |
| E5 | UNKNOWN đúng 24 giờ / quá 24 giờ | Chờ / FAILED | — |
| E6 | Hoàn chạy hai lần | Hoàn một lần | REFUNDED |
| E7 | Hoàn lỗi lần 4 / lần 5 | REQUESTED / FAILED + báo quản lý | — |
| E8 | Hoàn tay khi đang PROCESSING | `422 INVALID_REFUND_STATE` | Không đổi |
| E9 | Tiền trễ, chọn chỗ khác | CONFIRMED, refund CANCELLED | — |
| E10 | Tiền trễ, không chọn 30 phút | REFUNDED | — |
| E11 | Thu sai số tiền / sai hình thức | `422` | Không đổi |
| E12 | Kỹ thuật thu tiền | `403` | Không đổi |
| E13 | Trả hai lần online | Cùng một giao dịch | 1 dòng |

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
| `PaymentRecoveryIntegrationTest` (6 test) | Integration | E1, E2, E6, E9–E13 |
| `PaymentServiceTest` (6 test mới) | Unit | E3, E4, E5 |
| `RefundServiceTest` (8 test mới), `RefundProcessingServiceTest` (3 test) | Unit | E6, E7, E8 |

### 7.2. Kiểm tra tay

```bash
curl -X POST "localhost:8080/api/payments/sandbox/<txn>/complete?amount=<tiền>&webhook=false"   # chờ khoảng 2–3 phút, đơn tự CONFIRMED
```

Tài khoản mẫu: mật khẩu `Cowork@123`.

---

## 8. Sau khi AI làm xong — tự đánh giá spec

| Câu hỏi | Trả lời |
|---|---|
| Code chạy đúng ngay lần đầu? | Không hoàn toàn: có lỗi biên dịch và test lệch chữ ký khi sửa hàng loạt, đã sửa trước khi báo xong. |
| Phải chat lại mấy lần để sửa? | 0. |
| AI làm sai ở đâu? | Không còn lỗi đã biết. |
| Spec bị hở ở mục nào (thiếu edge case, mơ hồ, thiếu tên file...)? | AI tự quyết: khách có 30 phút chọn chỗ; thu tại quầy phải thu đủ; FAILED được hoàn tay; bỏ qua "thanh toán trùng" cũ đổi thành hoàn lại vì mỗi giao dịch chỉ xử lý một lần. `BookingServiceTest` 038, 119 và `RefundServiceTest` 010 sửa theo hành vi mới. |
| Lần sau cần bổ sung gì vào template? | Không có. |

---

## Checklist

- [x] Mục 2 có tên file và tên hàm thật, đã mở code ra kiểm tra.
- [x] Mục 3 ghi đủ kiểu dữ liệu, null, mặc định, dữ liệu cũ.
- [x] Mục 5 không có câu kiểu "xử lý cho phù hợp" hay "kiểm tra hợp lệ" mà không nói kiểm tra cái gì.
- [x] Mục 6 có các tình huống chính của ticket: quyền, sai trạng thái, biên, đồng thời, lỗi giữa chừng.
- [x] Mỗi edge case có kết quả cụ thể.
- [x] Đã ghi mục "Ngoài phạm vi" và "File không được đụng".
