# SPEC: Báo cáo lấp đầy, doanh thu, vận hành, khuyến mãi

| Mục | Nội dung |
|---|---|
| Loại | Tính năng mới |
| Liên kết | ticket-request/bao-cao.md Prompt 1 · UC22 · FR-RPT-01..05 |
| Người viết | huydao123-tech (code và spec do AI viết) |
| Ngày | 2026-11-23 |

---

## 1. Mục tiêu (Goal)

Quản lý xem tỷ lệ lấp đầy (heatmap), doanh thu, vận hành, hiệu quả khuyến mãi của chi nhánh, xuất Excel / PDF.

Đã xử lý: `ticket-request/bao-cao.md` **Prompt 1** (xong). Prompt do AI viết theo yêu cầu "điền cả prompt vào các file ticket request" của người dùng trong chat, trạng thái để `open` cho người dùng tự chuyển. Không hỏi lại câu nào.

### 1.1. Bug (chỉ điền nếu là sửa lỗi)

Không có — đây là tính năng mới.

### 1.2. Ngoài phạm vi (Out of scope)

- Bảng tổng hợp sẵn / read replica: chưa cần, giới hạn 92 ngày mỗi lần.
- PDF tạo ở server (dùng chức năng in của trình duyệt).

## 2. Context — code hiện tại liên quan

### 2.1. Luồng hiện tại

```
GET /api/reports/* → ReportController → ReportService → repository (đơn, khoản tiền, hoàn, ticket, voucher, gói)
GET /api/reports/export → ReportService.exportExcel → XlsxWriter
```

### 2.2. File sẽ phải sửa / tạo

| File | Sửa hay tạo mới | Sửa cái gì |
|---|---|---|
| `ReportService`, `XlsxWriter`, `ReportController`, `dto/ReportDtos` | Tạo | Như mục 5 |
| `BookingRepository`, `PaymentRepository`, `RefundRepository`, `VoucherRedemptionRepository`, `MembershipUsageRepository`, `TicketRepository`, `CompensationRepository` | Sửa / tạo | Truy vấn theo chi nhánh + khoảng ngày |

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

Không có.

### 3.2. SQL

Không có thay đổi riêng cho ticket này. Vẫn phải chạy `backend/db/upgrade-hoan-thien.sql` (tài khoản `postgres`) vì ứng dụng bản mới kiểm tra cấu trúc của mọi bảng lúc khởi động.

### 3.3. Dữ liệu cũ

Không có.

### 3.4. Entity / DTO cần cập nhật

Không có.

---

## 4. API Contract

### `GET /api/reports/occupancy|revenue|operations|promotions|export?branchId=&from=&to=` — QL, AD (`type` tùy chọn cho occupancy)

**Lỗi**: `422 INVALID_TIME_RANGE`, `422 REPORT_RANGE_TOO_LONG` (> 92 ngày), `403 FORBIDDEN` / `BRANCH_FORBIDDEN`.

---

## 5. Logic Flow — các bước xử lý

1. Lấp đầy: phút của đơn khách có mặt, cắt vào ô (thứ, giờ), chia cho phút mở cửa × số vị trí.
2. Doanh thu theo ngày sử dụng, từ `booking_charge` của đơn đã xác nhận trở đi; thuần = phải thu + bán gói − voucher − khấu trừ gói − hoàn tiền. Voucher đền bù chỉ liệt kê.
3. Excel: 4 sheet, ghi bằng `java.util.zip`, không thêm thư viện.

### 5.1. Quy tắc nghiệp vụ / công thức

| Quy tắc | Công thức | Ví dụ |
|---|---|---|
| Lấp đầy | phút dùng / (phút mở cửa × số vị trí × số ngày) | 120 / (900 × 1 × 1) = 13,33% |

### 5.2. Transaction và đồng thời

Chỉ đọc.

---

## 6. Edge Cases — mục quan trọng nhất

| # | Tình huống | Kết quả mong đợi | Dữ liệu sau đó |
|---|---|---|---|
| E1 | 1 đơn dùng 2 giờ, 1 đơn chưa tới | Lấp đầy 120/900 | — |
| E2 | Ô heatmap 9 giờ thứ Tư | 60 phút | — |
| E3 | Doanh thu 2 đơn 2.000.000 | 4.000.000, thực thu 4.000.000 | — |
| E4 | `to` trước `from` | `422 INVALID_TIME_RANGE` | — |
| E5 | Quá 92 ngày | `422 REPORT_RANGE_TOO_LONG` | — |
| E6 | Lễ tân xem | `403` | — |
| E7 | Xuất Excel | File xlsx đủ 4 sheet | — |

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
| `ManagementIntegrationTest.reportsCoverOccupancyRevenueOperationsAndExport` | Integration | E1–E7 |

### 7.2. Kiểm tra tay

```bash
Trang nhân viên → Báo cáo (ha.do@cowork.example)
```

Tài khoản mẫu: mật khẩu `Cowork@123`.

---

## 8. Sau khi AI làm xong — tự đánh giá spec

| Câu hỏi | Trả lời |
|---|---|
| Code chạy đúng ngay lần đầu? | Không hoàn toàn: có lỗi biên dịch và test lệch chữ ký khi sửa hàng loạt, đã sửa trước khi báo xong. |
| Phải chat lại mấy lần để sửa? | 0. |
| AI làm sai ở đâu? | Không còn lỗi đã biết. |
| Spec bị hở ở mục nào (thiếu edge case, mơ hồ, thiếu tên file...)? | AI tự quyết: doanh thu ghi theo ngày sử dụng, hoàn tiền ghi theo ngày hoàn xong; đơn NO_SHOW vẫn tính doanh thu (không hoàn). Chưa đo tốc độ với 10 triệu đơn. File Excel chưa mở thử bằng Excel, mới kiểm cấu trúc. |
| Lần sau cần bổ sung gì vào template? | Không có. |

---

## Checklist

- [x] Mục 2 có tên file và tên hàm thật, đã mở code ra kiểm tra.
- [x] Mục 3 ghi đủ kiểu dữ liệu, null, mặc định, dữ liệu cũ.
- [x] Mục 5 không có câu kiểu "xử lý cho phù hợp" hay "kiểm tra hợp lệ" mà không nói kiểm tra cái gì.
- [x] Mục 6 có các tình huống chính của ticket: quyền, sai trạng thái, biên, đồng thời, lỗi giữa chừng.
- [x] Mỗi edge case có kết quả cụ thể.
- [x] Đã ghi mục "Ngoài phạm vi" và "File không được đụng".
