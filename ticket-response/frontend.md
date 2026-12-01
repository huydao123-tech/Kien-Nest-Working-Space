# SPEC: Giao diện web cho khách, quầy, kỹ thuật, quản lý

| Mục | Nội dung |
|---|---|
| Loại | Tính năng mới |
| Liên kết | ticket-request/frontend.md Prompt 1 · SRS 6.1 · UC01–UC23 · FR-SRCH-02, FR-BOOK-05, FR-ADM-01 · NFR-11, NFR-13 |
| Người viết | huydao123-tech (code và spec do AI viết) |
| Ngày | 2026-11-23 |

---

## 1. Mục tiêu (Goal)

Toàn bộ chức năng có giao diện: khách đặt chỗ tới lúc ra về, lễ tân vận hành, kỹ thuật xử lý sự cố, quản lý cấu hình và xem báo cáo.

Đã xử lý: `ticket-request/frontend.md` **Prompt 1** (xong). Prompt do AI viết theo yêu cầu "điền cả prompt vào các file ticket request" của người dùng trong chat, trạng thái để `open` cho người dùng tự chuyển. Không hỏi lại câu nào.

### 1.1. Bug (chỉ điền nếu là sửa lỗi)

Không có — đây là tính năng mới.

### 1.2. Ngoài phạm vi (Out of scope)

- Ứng dụng mobile riêng (web responsive từ 375px).
- Tiếng Anh (NFR-13): mới có tiếng Việt.
- Test tự động cho giao diện.

## 2. Context — code hiện tại liên quan

### 2.1. Luồng hiện tại

```
frontend/ (React + Vite + TypeScript) → fetch /api/* → backend
npm run dev: cổng 5173, chuyển tiếp /api sang 8080
npm run build: xuất vào backend/src/main/resources/static → mở thẳng http://localhost:8080
```

### 2.2. File sẽ phải sửa / tạo

| File | Sửa hay tạo mới | Sửa cái gì |
|---|---|---|
| `frontend/src/lib/*` | Tạo | Gọi API, đăng nhập, định dạng, thành phần chung |
| `frontend/src/pages/customer/*` | Tạo | Tìm chỗ, giữ chỗ, thanh toán, đơn, tài khoản, gói, tra cứu, kiosk |
| `frontend/src/pages/staff/*` | Tạo | Vận hành, walk-in, đơn, gọi món, sự cố, bảo trì, đền bù, báo cáo, hoàn tiền, sơ đồ kéo thả, danh mục, tham số, nhật ký |
| `SecurityConfig`, `BookingDtos.BookingResponse`, `BookingRepository` | Sửa | Cho phép file tĩnh; thêm tên khách, mã vị trí vào response |
| `backend/.gitignore` | Sửa | Bỏ qua `static/`, `uploads/` |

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

### `BookingResponse` thêm `customerName`, `customerPhone`, `resourceCode`, `resourceName`, `resourceType`, `branchId`, `channel` (không bỏ trường cũ).

---

## 5. Logic Flow — các bước xử lý

1. Đường dẫn dạng `#/…` (HashRouter) nên backend chỉ phục vụ `index.html`.
2. Token lưu localStorage; token khách vãng lai theo từng đơn lưu sessionStorage.
3. Menu nhân viên theo vai trò; chi nhánh cố định theo tài khoản, admin được chọn.
4. Màn hình vận hành đọc SSE bằng fetch (EventSource không gửi được token), mất kết nối thì nối lại sau 5 giây.

### 5.1. Quy tắc nghiệp vụ / công thức

| Quy tắc | Công thức | Ví dụ |
|---|---|---|
| Định dạng | dd/MM/yyyy, 24h, VND | 140.000đ, 11:00–13:00, 23/11/2026 |

### 5.2. Transaction và đồng thời

Không có (phía trình duyệt). Nút bị khóa khi đang gửi để tránh bấm hai lần.

---

## 6. Edge Cases — mục quan trọng nhất

| # | Tình huống | Kết quả mong đợi | Dữ liệu sau đó |
|---|---|---|---|
| E1 | Hết giờ giữ chỗ khi đang ở trang thanh toán | Báo hết giờ, ẩn nút trả | — |
| E2 | Token hết hạn / bị thu hồi | Đăng xuất, về trang đăng nhập | — |
| E3 | Mất mạng | Báo "Không kết nối được máy chủ" | — |
| E4 | Vai trò không có quyền | Không hiện menu; API vẫn chặn 403 | — |
| E5 | Hết chỗ | Hiện gợi ý | — |
| E6 | Màn hình 375px | Không cuộn ngang | — |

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
| `npm run build` (TypeScript strict, 0 lỗi) | Build | kiểu dữ liệu khớp API |
| Chạy tay trên trình duyệt với backend + PostgreSQL 18 tạm | Tay | Đã đi: tự gán + add-on + thanh toán, voucher, đổi giờ trả thêm, báo sự cố kèm ảnh, hủy + hoàn 2 giao dịch, mua gói mất webhook, kiosk, walk-in, đổi chỗ, gọi món, gia hạn, thu tiền, đền bù + duyệt, check-out, realtime, báo cáo, xuất Excel, sơ đồ, bảng giá, mọi tab danh mục, màn 375px |
| Chưa đi tay | — | E1, E2, E3; quét camera; kéo thả bằng chuột (đã thử bằng bàn phím); đăng ký bằng OTP; trang kỹ thuật, gợi ý hết chỗ, in PDF |

### 7.2. Kiểm tra tay

```bash
cd frontend
npm install
npm run build      # rồi chạy backend, mở http://localhost:8080
npm run dev        # hoặc chạy riêng ở http://localhost:5173
```

Tài khoản mẫu: mật khẩu `Cowork@123`.

---

## 8. Sau khi AI làm xong — tự đánh giá spec

| Câu hỏi | Trả lời |
|---|---|
| Code chạy đúng ngay lần đầu? | Không hoàn toàn: có lỗi biên dịch và test lệch chữ ký khi sửa hàng loạt, đã sửa trước khi báo xong. |
| Phải chat lại mấy lần để sửa? | 0. |
| AI làm sai ở đâu? | Không còn lỗi đã biết. |
| Spec bị hở ở mục nào (thiếu edge case, mơ hồ, thiếu tên file...)? | AI tự quyết (request không nói công nghệ): React 19 + Vite + TypeScript; thư viện chạy: `react`, `react-dom`, `react-router-dom`, `qrcode-generator`. Trang thanh toán là cổng giả lập. Phông chữ Be Vietnam Pro tải từ Google Fonts. |
| Lần sau cần bổ sung gì vào template? | Không có. |

---

## Checklist

- [x] Mục 2 có tên file và tên hàm thật, đã mở code ra kiểm tra.
- [x] Mục 3 ghi đủ kiểu dữ liệu, null, mặc định, dữ liệu cũ.
- [x] Mục 5 không có câu kiểu "xử lý cho phù hợp" hay "kiểm tra hợp lệ" mà không nói kiểm tra cái gì.
- [x] Mục 6 có các tình huống chính của ticket: quyền, sai trạng thái, biên, đồng thời, lỗi giữa chừng.
- [x] Mỗi edge case có kết quả cụ thể.
- [x] Đã ghi mục "Ngoài phạm vi" và "File không được đụng".
