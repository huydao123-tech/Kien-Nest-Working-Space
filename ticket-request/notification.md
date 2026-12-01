Prompt 1(open):
- viết tính năng cảnh bảo hết giờ sau 15 phút
- thông báo khi Đổi chỗ, hoàn tiền xong, bảo trì ảnh hưởng, đền bù
- thông báo cho quầy khi overstay
- tự đánh dấu no-show cho đơn khong duoc check-in, gửi thong bao cho khach
# Prompt 2(open)
- áp dụng outbox pattern cho thông báo: không gửi ngay trong transaction nữa mà ghi vào notification_job, có job đọc ra rồi gửi. Gửi lỗi thì thử lại, quá số lần thì FAILED. Chạy 2 server cũng không được gửi trùng
- nhắc lịch trước 30 phút giờ bắt đầu. Đổi giờ / hủy đơn thì lịch nhắc phải đổi / hủy theo
- kênh chính lỗi thì gửi lại qua kênh dự phòng
