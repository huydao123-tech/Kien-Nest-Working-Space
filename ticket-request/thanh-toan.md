# Prompt 1(open)
- không gọi cổng thanh toán trong transaction nữa. Gọi lỗi thì lần sau dùng lại đúng idempotency key cũ
- đối soát: job chủ động hỏi cổng các giao dịch chưa rõ kết quả (webhook không về)
- hoàn tiền tự động qua API của cổng, theo dõi tới khi xong, lỗi quá số lần thì báo quản lý. Chạy lại cũng không được hoàn 2 lần
- tiền về trễ mà chỗ đã bị chiếm thì cho khách chọn chỗ tương đương, không chọn thì hoàn tiền
- lễ tân ghi nhận thanh toán tại quầy: tiền mặt, POS
- xuất hóa đơn / biên lai cho đơn
