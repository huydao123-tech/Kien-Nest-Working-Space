# SPEC: Gọi món, báo sự cố

| Mục | Nội dung |
|---|---|
| Loại | Tính năng mới |
| Liên kết | ticket-request/dich-vu-tai-cho.md Prompt 1 · UC10, UC11, UC17 · FR-SVC-01..03, FR-CHK-03, FR-OPS-06 · BR-10 |
| Người viết | huydao123-tech (code và spec do AI viết) |
| Ngày | 2026-11-23 |

---

## 1. Mục tiêu (Goal)

Khách đang ngồi gọi món, quầy phục vụ và tính vào đơn; báo sự cố kèm ảnh và theo dõi; nhân viên xử lý ticket.

Đã xử lý: `ticket-request/dich-vu-tai-cho.md` **Prompt 1** (xong). Prompt do AI viết theo yêu cầu "điền cả prompt vào các file ticket request" của người dùng trong chat, trạng thái để `open` cho người dùng tự chuyển. Không hỏi lại câu nào.

### 1.1. Bug (chỉ điền nếu là sửa lỗi)

Không có — đây là tính năng mới.

### 1.2. Ngoài phạm vi (Out of scope)

- Thanh toán món ngay lúc gọi (món cộng vào đơn, trả online hoặc tại quầy).
- Quét virus ảnh; lưu ảnh trên S3 (đang lưu thư mục máy chủ).

## 2. Context — code hiện tại liên quan

### 2.1. Luồng hiện tại

```
POST /api/bookings/{id}/service-orders → ServiceOrderService.place → …/prepare → …/deliver (thêm khoản SERVICE) hoặc …/reject
POST /api/tickets → TicketService.create → POST /api/tickets/{id}/attachments → FileStorage.store
PUT /api/tickets/{id}, POST …/assign → TicketService.update / assign
```

### 2.2. File sẽ phải sửa / tạo

| File | Sửa hay tạo mới | Sửa cái gì |
|---|---|---|
| `ServiceOrderService`, `TicketService`, `ServiceController`, `dto/ServiceDtos` | Tạo | Gọi món, ticket |
| `FileStorage`, `UploadProperties`, `UploadConfig` | Tạo | Ảnh tại `/uploads/**` |
| `ServiceOrderRepository`, `TicketRepository` | Tạo | Truy vấn + khóa |
| `ChargeType` | Sửa | `SERVICE` |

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
| `service_order` | Thêm cột | `reject_reason` | `varchar(255)` | Có | NULL | |
| `ticket` | Thêm cột | `resolution` | `varchar(500)` | Có | NULL | |
| `booking_charge` | Sửa CHECK | `charge_type` | | | | thêm `SERVICE` |

### 3.2. SQL

Tài khoản: `postgres`. Chạy **một lần** cả file `backend/db/upgrade-hoan-thien.sql` (dùng chung cho mọi ticket đợt này, chạy lại không lỗi, không xóa dữ liệu) trong pgAdmin trên database `working-space`. Đã kiểm tra: database cũ chạy file này có cấu trúc giống hệt database tạo mới bằng `schema.sql`. Phần liên quan ticket này:

```sql
ALTER TABLE service_order ADD COLUMN IF NOT EXISTS reject_reason varchar(255);
ALTER TABLE ticket ADD COLUMN IF NOT EXISTS resolution varchar(500);
```

### 3.3. Dữ liệu cũ

Không đổi.

### 3.4. Entity / DTO cần cập nhật

| Lớp | Field mới | Kiểu |
|---|---|---|
| `ServiceOrder` | `rejectReason` | `String` |
| `Ticket` | `resolution` | `String` |

---

## 4. API Contract

### `GET /api/menu?branchId=` — công khai
### `POST/GET /api/bookings/{id}/service-orders` — khách của đơn, LT, QL, AD
### `GET /api/service-orders?branchId=`, `POST /api/service-orders/{id}/prepare|deliver|reject` — LT, QL, AD
### `POST /api/tickets`, `POST /api/tickets/{id}/attachments` (multipart `file`), `GET /api/tickets/{id}`, `GET /api/me/tickets`
### `GET /api/tickets?branchId=&openOnly=`, `PUT /api/tickets/{id}`, `POST /api/tickets/{id}/assign` — mọi nhân viên

**Lỗi**

| HTTP | `code` | Khi nào |
|---|---|---|
| 422 | `INVALID_BOOKING_STATE` | Gọi món khi chưa check-in |
| 409 | `MENU_ITEM_UNAVAILABLE` | Món hết / chi nhánh khác |
| 422 | `INVALID_ORDER_STATE`, `INVALID_TICKET_STATE`, `RESOLUTION_REQUIRED` | Sai bước |
| 422 | `INVALID_IMAGE`, `TOO_MANY_FILES` · 400 `FILE_TOO_LARGE` | Ảnh |

---

## 5. Logic Flow — các bước xử lý

1. Gọi món: khóa dòng đơn, đếm cốc miễn phí còn lại (1 + đền bù − đã dùng), tách dòng miễn phí.
2. Giao: khóa đơn gọi món rồi khóa đơn đặt chỗ, thêm khoản SERVICE.
3. Ticket mạng → HIGH; báo kỹ thuật + lễ tân chi nhánh; đổi trạng thái thì báo khách.

### 5.1. Quy tắc nghiệp vụ / công thức

| Quy tắc | Công thức | Ví dụ |
|---|---|---|
| Cốc miễn phí | Cốc đầu của đơn = 0đ | 2 cà phê 29.000 → 29.000; lần sau 2 cốc → 58.000 |

### 5.2. Transaction và đồng thời

Hai lần gọi món cùng lúc: khóa `booking` nên chỉ một lần được cốc miễn phí. Hai nhân viên cùng giao: khóa `service_order`, người sau nhận lỗi.

---

## 6. Edge Cases — mục quan trọng nhất

| # | Tình huống | Kết quả mong đợi | Dữ liệu sau đó |
|---|---|---|---|
| E1 | Gọi khi chưa check-in | `422` | Không đổi |
| E2 | Cốc đầu miễn phí, lần sau không | Đúng giá | — |
| E3 | Giao hai lần | `422 INVALID_ORDER_STATE` | Tính tiền một lần |
| E4 | Từ chối | Không tính tiền | REJECTED |
| E5 | Ticket mạng | HIGH | OPEN |
| E6 | File không phải ảnh | `422 INVALID_IMAGE` | Không lưu |
| E7 | Khách đóng ticket | `403` | Không đổi |
| E8 | RESOLVED không ghi cách xử lý | `422 RESOLUTION_REQUIRED` | Không đổi |
| E9 | RESOLVED → ON_HOLD | `422 INVALID_TICKET_STATE` | Không đổi |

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
| `StayIntegrationTest.firstDrinkIsFreeAndDeliveredItemsAreCharged` | Integration | E1–E4 |
| `StayIntegrationTest.networkTicketIsHighPriorityAndCustomerFollowsIt` | Integration | E5–E9 |

### 7.2. Kiểm tra tay

```bash
Trang đơn của khách → Gọi món; trang nhân viên → Gọi món
```

Tài khoản mẫu: mật khẩu `Cowork@123`.

---

## 8. Sau khi AI làm xong — tự đánh giá spec

| Câu hỏi | Trả lời |
|---|---|
| Code chạy đúng ngay lần đầu? | Không hoàn toàn: có lỗi biên dịch và test lệch chữ ký khi sửa hàng loạt, đã sửa trước khi báo xong. |
| Phải chat lại mấy lần để sửa? | 0. |
| AI làm sai ở đâu? | Không còn lỗi đã biết. |
| Spec bị hở ở mục nào (thiếu edge case, mơ hồ, thiếu tên file...)? | AI tự quyết: tính tiền lúc giao; nhận dạng ảnh theo byte đầu file, tên file UUID; tối đa 5 ảnh × 5 MB. Không có test đồng thời riêng cho cốc miễn phí. |
| Lần sau cần bổ sung gì vào template? | Không có. |

---

## Checklist

- [x] Mục 2 có tên file và tên hàm thật, đã mở code ra kiểm tra.
- [x] Mục 3 ghi đủ kiểu dữ liệu, null, mặc định, dữ liệu cũ.
- [x] Mục 5 không có câu kiểu "xử lý cho phù hợp" hay "kiểm tra hợp lệ" mà không nói kiểm tra cái gì.
- [x] Mục 6 có các tình huống chính của ticket: quyền, sai trạng thái, biên, đồng thời, lỗi giữa chừng.
- [x] Mỗi edge case có kết quả cụ thể.
- [x] Đã ghi mục "Ngoài phạm vi" và "File không được đụng".
