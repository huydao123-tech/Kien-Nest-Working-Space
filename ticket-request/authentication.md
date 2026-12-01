# Prompt 1(close)
-hãy viết cho tao chức năng đăng kí, đăng nhập cho hệ thống và cả phân quyền rbac, sử dụng spring security, jwt
"ADMIN"
"MANAGER"
"RECEPTIONIST"
"TECHNICIAN"
"RECEPTIONIST". Đây là các role
Kèm theo các chức năng CRUD tương ứng với các bảng da có trong db. Role nào được c,r,u,d dữ liệu gì thì mày tự nghĩ và report lại cho tao trong
file response
# Prompt 2(close)
Hãy viết tính năng cho phép member Sửa hồ sơ, đổi / quên mật khẩu, xem số giờ gói còn lại ở trong trang hồ sơ
# Prompt 3(open)
- phân quyền theo chi nhánh: nhân viên có chi nhánh chỉ xem và thao tác được dữ liệu của chi nhánh mình, admin (không gán chi nhánh) thì xem hết
- đổi mật khẩu, quên mật khẩu, khóa tài khoản nhân viên thì token cũ phải hết hiệu lực ngay
- khách vãng lai chưa có cách xem đơn. Cho tra cứu đơn bằng mã đơn + SĐT, chỉ xem và thao tác được đúng đơn đó
