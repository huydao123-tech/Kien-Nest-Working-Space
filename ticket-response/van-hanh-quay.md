# SPEC: Vận hành tại quầy: walk-in, màn hình realtime, đổi chỗ, đền bù, nhật ký

| Mục | Nội dung |
|---|---|
| Loại | Tính năng mới |
| Liên kết | ticket-request/van-hanh-quay.md Prompt 1 · UC13–UC18 · FR-OPS-01..09 · BR-08, BR-18 · NFR-04, NFR-10 |
| Người viết | huydao123-tech (code và spec do AI viết) |
| Ngày | 2026-11-23 |

---

## 1. Mục tiêu (Goal)

Lễ tân tạo đơn và thu tiền tại quầy, nhìn được tình trạng từng vị trí theo thời gian thực, đổi chỗ, xử lý đơn bị bảo trì, đền bù có duyệt, mọi thao tác có nhật ký.

Đã xử lý: `ticket-request/van-hanh-quay.md` **Prompt 1** (xong). Prompt do AI viết theo yêu cầu "điền cả prompt vào các file ticket request" của người dùng trong chat, trạng thái để `open` cho người dùng tự chuyển. Không hỏi lại câu nào.

### 1.1. Bug (chỉ điền nếu là sửa lỗi)

Không có — đây là tính năng mới.

### 1.2. Ngoài phạm vi (Out of scope)

- Hoán đổi chỗ giữa hai khách trong một thao tác.
- Chế độ offline.

## 2. Context — code hiện tại liên quan

### 2.1. Luồng hiện tại

```
POST /api/walk-ins → FrontDeskService.walkIn → BookingService.hold(WALK_IN) → CounterPaymentService.collect → checkIn
GET /api/ops/dashboard → OpsService.snapshot; GET /api/ops/stream (SSE) ← OpsStreamService.publishChanges (2 giây)
POST /api/bookings/{id}/swap → RelocationService.swap
POST /api/compensations → CompensationService.propose → approve / reject
AuditService.record (cùng transaction)
```

### 2.2. File sẽ phải sửa / tạo

| File | Sửa hay tạo mới | Sửa cái gì |
|---|---|---|
| `FrontDeskService`, `OpsService`, `OpsStreamService`, `RelocationService`, `CompensationService`, `AuditService` | Tạo | Nghiệp vụ |
| `OpsController`, `ServiceController`, `SystemController` | Tạo | API |
| `ResourceService` | Sửa | Khóa dòng khi bảo trì, đơn bị ảnh hưởng |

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
| `booking` | Thêm cột | `channel` | `varchar(10)` | Không | `ONLINE` | `ONLINE` / `WALK_IN` |
| `booking_charge` | Sửa CHECK | | | | | thêm `SWAP_DIFFERENCE` |
| `compensation` | Thêm cột | `status`, `reason`, `decided_at` | `varchar(20)`, `varchar(500)`, `timestamp(6)` | Không / Có / Có | `APPROVED` | |

### 3.2. SQL

Tài khoản: `postgres`. Chạy **một lần** cả file `backend/db/upgrade-hoan-thien.sql` (dùng chung cho mọi ticket đợt này, chạy lại không lỗi, không xóa dữ liệu) trong pgAdmin trên database `working-space`. Đã kiểm tra: database cũ chạy file này có cấu trúc giống hệt database tạo mới bằng `schema.sql`. Phần liên quan ticket này:

```sql
ALTER TABLE booking ADD COLUMN IF NOT EXISTS channel varchar(10) NOT NULL DEFAULT 'ONLINE';
ALTER TABLE compensation ADD COLUMN IF NOT EXISTS status varchar(20) NOT NULL DEFAULT 'APPROVED';
```

### 3.3. Dữ liệu cũ

Đơn cũ = ONLINE. Khoản đền bù cũ = APPROVED.

### 3.4. Entity / DTO cần cập nhật

| Lớp | Field mới | Kiểu |
|---|---|---|
| `Booking` | `channel` | `BookingChannel` |
| `Compensation` | `status`, `reason`, `decidedAt` | — |

---

## 4. API Contract

### `POST /api/walk-ins` `{booking, paymentMethod?, checkInNow}` — LT, QL, AD
### `GET /api/ops/dashboard?branchId=`, `GET /api/ops/stream?branchId=` (SSE) — mọi nhân viên
### `POST /api/bookings/{id}/swap` `{resourceId, centerFault, reason}` — LT, QL, AD
### `GET /api/resources/{id}/affected-bookings` — mọi nhân viên
### `POST/GET /api/compensations`, `POST /api/compensations/{id}/approve|reject` — LT tạo; QL, AD duyệt
### `GET /api/admin/audit-logs` — QL, AD

**Lỗi**: `409 SLOT_UNAVAILABLE`, `409 BOOKING_NOT_PAID`, `422 SWAP_TOO_LATE`, `422 COMPENSATION_TOO_LARGE`, `422 INVALID_COMPENSATION_STATE`, `403 BRANCH_FORBIDDEN`.

---

## 5. Logic Flow — các bước xử lý

1. Walk-in: giữ chỗ, thu đủ, check-in trong **một** transaction; bước nào lỗi thì không có đơn.
2. Màn hình: trạng thái suy ra từ đơn + giờ hiện tại; job so dấu vân tay ảnh chụp mỗi 2 giây, khác thì đẩy sự kiện, trình duyệt tải lại.
3. Đổi chỗ: khóa vị trí cũ và mới theo id tăng dần → kiểm trống cả khung giờ, lịch bảo trì, add-on → khách yêu cầu thì thu `max(0, giá mới − giá cũ)` phần còn lại, lỗi trung tâm thì 0.
4. Đền bù: trong hạn mức → áp dụng ngay (voucher `DB…` 90 ngày, cốc miễn phí, yêu cầu hoàn); vượt → PENDING.

### 5.1. Quy tắc nghiệp vụ / công thức

| Quy tắc | Công thức | Ví dụ |
|---|---|---|
| Chênh lệch đổi chỗ | (giá mới − giá cũ) × block còn lại, không âm | Hot Desk → Bàn cố định 2 giờ: 4 × 10.000 = 40.000 |
| Hạn mức | 1 cốc luôn được; tiền ≤ `staff.compensation_limit` | Lễ tân 100.000: 100.000 duyệt ngay, 100.001 chờ |

### 5.2. Transaction và đồng thời

Deadlock: hai lễ tân đổi chéo A→B, B→A luôn khóa cùng thứ tự. Bảo trì khóa dòng vị trí nên đơn đặt cùng lúc hoặc có trong danh sách báo, hoặc bị chặn.

---

## 6. Edge Cases — mục quan trọng nhất

| # | Tình huống | Kết quả mong đợi | Dữ liệu sau đó |
|---|---|---|---|
| E1 | Walk-in đủ bước | CHECKED_IN, WALK_IN | payment CASH |
| E2 | Walk-in cùng chỗ | `409 SLOT_UNAVAILABLE` | Không đổi |
| E3 | Walk-in quá sớm | `422 CHECK_IN_TOO_EARLY` | Rollback, chỗ vẫn trống |
| E4 | Khách đòi nâng hạng | Nợ thêm 40.000 | — |
| E5 | Lỗi trung tâm | Miễn phí, có nhật ký | — |
| E6 | Đổi vào chỗ có người | `409` | Không đổi |
| E7 | Đổi chéo đồng thời 5 vòng | Cả hai 200 | Không deadlock |
| E8 | Đền bù đúng / quá hạn mức | APPROVED / PENDING | — |
| E9 | Duyệt hai lần | `422` | Không đổi |
| E10 | Kỹ thuật tạo walk-in | `403` | Không đổi |
| E11 | Hoàn quá số đã trả | `422 COMPENSATION_TOO_LARGE` | Không đổi |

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
| `FrontDeskIntegrationTest` (5 test) | Integration (có đa luồng) | E1–E7, E10 |
| `StayIntegrationTest.compensationAboveLimitNeedsManagerApproval` | Integration | E8, E9, E11 |
| Trình duyệt trên PostgreSQL tạm: màn hình tự đổi trạng thái sau khi có đơn mới | Tay | realtime |

### 7.2. Kiểm tra tay

```bash
Mở http://localhost:8080/#/nhan-vien (huy.ngo@cowork.example)
```

Tài khoản mẫu: mật khẩu `Cowork@123`.

---

## 8. Sau khi AI làm xong — tự đánh giá spec

| Câu hỏi | Trả lời |
|---|---|
| Code chạy đúng ngay lần đầu? | Không hoàn toàn: có lỗi biên dịch và test lệch chữ ký khi sửa hàng loạt, đã sửa trước khi báo xong. |
| Phải chat lại mấy lần để sửa? | 0. |
| AI làm sai ở đâu? | Không còn lỗi đã biết. |
| Spec bị hở ở mục nào (thiếu edge case, mơ hồ, thiếu tên file...)? | AI tự quyết: SSE + so dấu vân tay thay vì WebSocket (chạy nhiều server vẫn đúng); đổi chỗ xét trống cả khung giờ của đơn; hạ hạng không hoàn (BR-08); voucher đền bù hạn 90 ngày. |
| Lần sau cần bổ sung gì vào template? | Không có. |

---

## Checklist

- [x] Mục 2 có tên file và tên hàm thật, đã mở code ra kiểm tra.
- [x] Mục 3 ghi đủ kiểu dữ liệu, null, mặc định, dữ liệu cũ.
- [x] Mục 5 không có câu kiểu "xử lý cho phù hợp" hay "kiểm tra hợp lệ" mà không nói kiểm tra cái gì.
- [x] Mục 6 có các tình huống chính của ticket: quyền, sai trạng thái, biên, đồng thời, lỗi giữa chừng.
- [x] Mỗi edge case có kết quả cụ thể.
- [x] Đã ghi mục "Ngoài phạm vi" và "File không được đụng".
