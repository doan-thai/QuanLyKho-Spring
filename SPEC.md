# ĐẶC TẢ KỸ THUẬT HỆ THỐNG SYNCSTOCK (SPRING CLOUD MICROSERVICES + MYSQL)

### Quy ước thời gian dùng chung (mục 1, 2.1, 2.4, 2.5, 2.6 và frontend)

- Thời gian nghiệp vụ mới dùng `Asia/Ho_Chi_Minh`. Backend lấy thời điểm qua `BusinessTime`, chuyển sang `LocalDateTime` Việt Nam đúng một lần, cắt tới microsecond cho `DATETIME(6)`. Không phụ thuộc múi giờ mặc định JVM, kể cả JVM UTC.
- Giữ kiểu cột `DATETIME(6)` và các trường JSON local không offset. Không gắn `Z` cho giá trị local; không dùng cấu hình TZ/JDBC/Hibernate như một phép chuyển đổi dữ liệu. Không dùng giờ DB để thay thế nguồn thời gian nghiệp vụ.
- Mỗi lần tạo phiếu nhập/xuất lấy một thời điểm chung cho phiếu và tất cả dòng lịch sử. Response tạo phiếu bổ sung `date` (ISO local datetime, không offset), giữ các trường cũ; frontend dùng `date` này để in, không dùng ngày trên form hay giờ máy khách. Sự kiện nhập lấy thời gian phiếu, giữ định dạng JSON sự kiện hiện tại tới giây.
- Ngày `from/to` của report là ngày lịch Việt Nam. `from` gồm mốc `00:00:00`; `to` gồm toàn bộ ngày cuối. Inventory giữ hợp đồng cận datetime `>= from`, `<= to`; report ánh xạ ngày cuối sang `23:59:59.999999`, tương đương trước đầu ngày kế tiếp với độ chính xác `DATETIME(6)`. Datetime truyền trực tiếp vẫn là cận local bao gồm. Hành vi input sai/offset hiện hữu không thay đổi trong bước này.
- Frontend tính hôm nay, tháng, nhóm biểu đồ và ngày in theo giờ Việt Nam độc lập múi giờ trình duyệt. CSV fallback giữ timestamp local như CSV/XLSX backend, không chuyển sang ISO UTC. Bộ lọc ngày frontend dùng khoảng đầu ngày đến trước đầu ngày kế tiếp để giữ phần lẻ giây cuối ngày. Thiếu ngày đã lưu hiển thị `-`, không tự gán giờ hiện tại cho giao dịch.
- Không sửa schema hoặc dịch dữ liệu lịch sử trong bước này. Ý nghĩa múi giờ của dữ liệu cũ chưa được chứng minh; phải đối chiếu cấu hình triển khai và chứng từ có mốc thời gian đáng tin cậy trước khi kết luận hoặc lập migration riêng. Không tự cộng/trừ 7 giờ. Việc hiển thị lịch sử không xác nhận rằng dữ liệu cũ đã được chuẩn hóa.
- Kiểm chứng bắt buộc với JVM UTC: trước/sau nửa đêm Việt Nam, đầu/cuối kỳ tới microsecond, cùng thời gian phiếu/lịch sử/report/response in và không chuyển múi giờ hai lần. Test H2 không thay thế round-trip MySQL thực tế; cần Docker cho các test MySQL/Testcontainers.

### Xác thực Bearer và triển khai frontend/API
- JWT chỉ lưu trong bộ nhớ Zustand; không persist token/role, không đọc lại phiên từ localStorage/sessionStorage. Khi khởi tạo, xóa khóa auth cũ `syncstock-auth-storage`. Reload/mở tab mới yêu cầu đăng nhập lại; không thêm refresh token.
- Axios gửi `Authorization: Bearer <token>`, `withCredentials=false`; mặc định production dùng base URL `/api`, dev dùng `http://localhost:5000/api`; có thể cấu hình `VITE_API_BASE_URL` (khác origin cần CORS allowlist tương ứng). Chặn request ra ngoài API đã cấu hình trước khi gắn token.
- Login giữ nguyên JSON chứa token, username, role, failedLoginCountInSession. Logout giữ endpoint/JSON hiện tại, thu hồi token từ Bearer và dọn cookie cũ; cookie không được dùng để chọn phiên thu hồi. Client chỉ dùng cookie phải chuyển sang Bearer; browser client cross-origin phải tắt withCredentials vì không còn hỗ trợ credentialed CORS.
- CSRF được tắt cho API vì credential xác thực chỉ được gửi chủ động qua header, không lấy từ cookie. Gateway chặn request cross-origin ngoài allowlist; đây không thay thế xác thực Bearer. SameSite=Lax không phải cơ chế bảo vệ CSRF duy nhất.
- Yêu cầu production: reverse proxy HTTPS phục vụ frontend và proxy `/api/**`, `/images/**` tới gateway cùng origin; redirect HTTP sang HTTPS, chỉ cho proxy truy cập gateway và giữ service trong mạng nội bộ. TLS/domain phải được cấu hình, kiểm chứng ở hạ tầng triển khai; task này không bổ sung nginx hay triển khai TLS.
- Token trong bộ nhớ vẫn chịu tác động của XSS đang hoạt động. Không đưa token vào URL/log; giữ cơ chế thu hồi phiên hiện có.

## 1. Kiến trúc Hạ tầng & Cơ sở dữ liệu MySQL
- **Runtime và nghiệm thu migration (MAP mục 10):** Compose/CI/test ghim MySQL `8.0.33`, RabbitMQ `3.13.7-management`. Flyway mặc định `baseline-on-migrate=false`; baseline V1 chỉ được bật có chủ đích sau preflight, không chứng minh schema đã đồng bộ. Quy trình DB trống, metadata/các ràng buộc/dữ liệu vi phạm và bản sao legacy ở [docs/MIGRATION_CHECKS.md](docs/MIGRATION_CHECKS.md). DB cũ **CHƯA nghiệm thu** khi chưa có dump đã loại dữ liệu nhạy cảm; không dùng volume/DB thật để kiểm thử.
- **Migration liên kết dòng phiếu (inventory V7, mục 2.4):** chạy khi đã dừng ghi inventory và có bản sao lưu. MySQL DDL có thể commit từng lệnh; nếu migration thất bại sau DDL, phải kiểm tra schema/dữ liệu trước khi phục hồi hoặc chạy lại, không tự xóa cột hay repair Flyway để bỏ qua lỗi. V7 từ chối cột liên kết tồn tại sẵn.
- **Container `mysql` (Port `3306:3306`):** Khởi chạy cùng script `scripts/init-mysql.sql` tạo sẵn 3 Databases:
  1. `auth_db` (dành riêng cho `auth-service`)
  2. `warehouse_db` (dành riêng cho `inventory-service`)
  3. `supplier_db` (dành riêng cho `supplier-service`)
- **Container `rabbitmq` (Port `5672`, `15672`):** Hạ tầng Message Broker sẵn sàng cho các tác vụ bất đồng bộ.
- **Docker Compose Orchestration:** Toàn bộ quan hệ phụ thuộc (`depends_on`) giữa các services sử dụng `condition: service_healthy` kết hợp cùng endpoint kiểm tra sức khỏe Spring Boot Actuator (`/actuator/health`) qua `wget` (hoặc ping cho MySQL và RabbitMQ). Đảm bảo mọi dịch vụ thượng tầng chỉ khởi động và tiếp nhận lưu lượng khi các dịch vụ phụ thuộc đã sẵn sàng hoàn toàn.

---

## 2. Đặc tả Chi tiết Từng Microservice

### 2.1. Module `common-lib` (Thư viện dùng chung nội bộ)
- Chứa `JwtTokenProvider` và `OncePerRequestFilter` (`JwtAuthenticationFilter`):
  - Chỉ trích xuất JWT từ Header `Authorization: Bearer <token>`; không xác thực bằng cookie.
  - Xác thực chữ ký HMAC-SHA256, `issuer`, `audience`, `expiration`.
  - Đọc claim `userId`, `username`, `role` và nạp vào `SecurityContextHolder` với `SimpleGrantedAuthority(role)`.
- Chứa `GlobalExceptionHandler` (`@RestControllerAdvice`) chuẩn hóa phản hồi lỗi `400`, `401`, `403`, `404`, `500`.

---

### 2.2. Service 1: `api-gateway` (Port `5000`)
- **Công nghệ:** `spring-cloud-starter-gateway-mvc` (hoặc Reactive Gateway).
- **Cấu hình Routing (Thay thế `yarp.json`):**
  - `/api/auth/**` -> `http://localhost:5001` (Docker: `http://auth-service:8080`)
  - `/api/inventory/**` -> `http://localhost:5002` (Docker: `http://inventory-service:8080`)
  - `/api/supplier/**` -> `http://localhost:5003` (Docker: `http://supplier-service:8080`)
  - `/api/report/**` -> `http://localhost:5004` (Docker: `http://report-service:8080`)
  - `/api/chat/**` -> `http://localhost:5005` (Docker: `http://ai-service:8080`)
  - `/images/**` -> `http://localhost:5002` (Để hiển thị ảnh sản phẩm từ `inventory-service`).
- **CORS Config:** Quản lý tập trung CORS tại `api-gateway`. Cho phép origins `http://localhost:5173`, `http://127.0.0.1:5173`, `http://localhost:4173` (và biến môi trường `CORS_ALLOWED_ORIGINS`), methods `GET, HEAD, POST, PUT, PATCH, DELETE, OPTIONS`, headers `Authorization, Content-Type, Idempotency-Key`, `allowCredentials = false`. Origin phải là HTTP(S) cụ thể, không wildcard hoặc đường dẫn; request cross-origin ngoài allowlist bị từ chối trước khi chuyển tiếp. Nếu danh sách allowed origins bị rỗng hoặc không hợp lệ, ứng dụng sẽ fail-fast khi khởi động (`IllegalStateException`), ngăn chặn việc âm thầm chặn request từ frontend.

---

### 2.3. Service 2: `auth-service` (Port `5001` - Database: `auth_db`)
- **Kiến trúc & Bảo mật:** auth-service là dịch vụ nội bộ (internal microservice) chỉ nhận request được điều hướng từ `api-gateway` (hoặc mạng nội bộ Docker `syncstock-network`). CORS được vô hiệu hóa có chủ đích tại auth-service vì được quản lý tập trung tại `api-gateway` (ngăn lỗi duplicate `Access-Control-Allow-Origin` header phía frontend). Trong Docker Compose, cổng của service không expose trực tiếp ra ngoài host.
- **Bảng `users` (Entity `User`):**
  - `id`: INT AUTO_INCREMENT (PK)
  - `username`: VARCHAR(50) UNIQUE NOT NULL
  - `password_hash`: VARCHAR(255) NOT NULL
  - `role`: VARCHAR(20) NOT NULL DEFAULT `'ThuKho'` (Validate: `^(Admin|ThuKho|KeToan)$`)
  - `is_active`: BOOLEAN NOT NULL DEFAULT `true`
- **API Endpoints:**
  1. `POST /api/auth/register` (Public):
     - Kiểm tra trùng `username`.
     - Nếu bảng `users` chưa có bất kỳ `Admin` nào -> Bắt buộc tài khoản đầu tiên đăng ký phải có `role = "Admin"`.
     - Nếu đã có `Admin` -> Chỉ cho phép đăng ký `role = "ThuKho"`.
     - Mã hóa password bằng `BCryptPasswordEncoder`.
     - Trả về `200 OK`: `{ "message": "Đăng ký thành công", "user": { "id", "username", "role", "isActive" } }`.
  2. `POST /api/auth/login` (Public):
     - Nếu `!user.isActive` -> Trả `401 { "message": "Tài khoản đã bị khóa." }`.
     - Nếu sai mật khẩu -> Tăng `FailedLoginCount` trong `HttpSession`, trả `401 { "message": "Sai username hoặc password", "failedLoginCountInSession": failed }`.
     - Nếu đúng -> Reset `FailedLoginCount = 0`, sinh JWT (chứa claims: `sub`, `unique_name`, `userId`, `username`, `role`), không phát cookie xác thực, chỉ xóa cookie `access_token` cũ (`Max-Age=0`, HttpOnly, Path=/, SameSite=Lax, Secure theo `APP_COOKIE_SECURE`) và trả `200 OK`:
       `{ "token", "username", "role", "failedLoginCountInSession": 0 }`.
  3. `GET /api/auth/admin` (Authority: `Admin`), `GET /api/auth/warehouse` (`Admin, ThuKho`), `GET /api/auth/report` (`Admin, KeToan`): Các API probe kiểm tra quyền.
  4. **Quản lý User (`/api/auth/users` - Chỉ `Admin`):**
     - `GET /api/auth/users?role=...`: Danh sách user sắp xếp theo `username`.
     - `POST /api/auth/users`: Tạo user mới với role `ThuKho` hoặc `KeToan`, trả `201 Created`.
     - `PUT /api/auth/users/{id}/role`: Cập nhật role (`ThuKho` | `KeToan`).
     - `PATCH /api/auth/users/{id}/status`: Khóa/Mở khóa tài khoản (`{ "isActive": boolean }`).
     - `DELETE /api/auth/users/{id}`: Xóa user (Chặn không cho phép xóa chính `userId` đang đăng nhập), trả `204 No Content`.

---

### 2.4. Service 3: `inventory-service` (Port `5002` - Database: `warehouse_db`)
- **Liên kết dòng chứng từ (Task 1, áp dụng cho mô tả inventory tại mục 2.4):** `stock_transactions` bổ sung `import_receipt_id` (FK tới `import_receipts`), `export_receipt_id` (FK tới `export_receipts`) và `line_number`. Phiếu mới ghi đúng một FK theo loại IMPORT/EXPORT và số dòng bắt đầu từ 1 theo thứ tự request, kể cả sản phẩm lặp. UNIQUE `(import_receipt_id,line_number)` / `(export_receipt_id,line_number)` và CHECK chặn liên kết kép, sai loại, số dòng thiếu/không dương. FK không cascade xóa dòng khi xóa phiếu; phiếu đang được dòng tham chiếu không thể xóa.
- **Dữ liệu cũ:** chỉ backfill khi ID trong ghi chú đúng mẫu do service sinh, tồn tại phiếu đúng loại, khớp thời điểm tới microsecond, nhà cung cấp và ghi chú/lý do. Thứ tự cũ phục hồi theo ID dòng tăng dần, không khẳng định đó là thứ tự request lịch sử. Dòng không đủ bằng chứng giữ cả ba cột NULL; migration báo số lượng và truy vấn `SELECT id FROM stock_transactions WHERE line_number IS NULL` để đối soát. Không sửa nội dung gốc, số lượng, giá, tồn hay tự tạo phiếu. Không được đảo tự động các phiếu chưa phục hồi đủ dòng. JSON/API và cách dựng snapshot analytics hiện tại chưa thay đổi trong Task 1.
- **Các Bảng MySQL (Entities):**
  1. `categories`: `id` (INT PK), `name` (VARCHAR(100) NOT NULL).
  2. `products`: `id` (INT PK), `name` (VARCHAR(255) NOT NULL), `category` (VARCHAR(100) NOT NULL), `unit` (VARCHAR(50) NOT NULL), `stock` (INT NOT NULL DEFAULT 0), `min_stock` (INT NOT NULL DEFAULT 10), `image_url` (VARCHAR(500)), `version` (BIGINT `@Version`).
  3. `import_receipts`: `id` (INT PK), `code` (VARCHAR(50)), `note` (VARCHAR(500)), `supplier_id` (INT NULL), `import_date` (DATETIME(6) NOT NULL).
  4. `export_receipts`: `id` (INT PK), `code` (VARCHAR(50)), `reason` (VARCHAR(500)), `export_date` (DATETIME(6) NOT NULL).
  5. `stock_transactions`: `id` (INT PK), `product_id` (INT NOT NULL), `transaction_type` (VARCHAR(20) NOT NULL: `"IMPORT"` | `"EXPORT"`), `quantity` (INT NOT NULL), `unit_price` (DECIMAL(18,2) NOT NULL DEFAULT 0), `supplier_id` (INT NULL), `transaction_date` (DATETIME(6) NOT NULL), `note` (VARCHAR(500)).
- **Data Seeding (`CommandLineRunner`):** Nếu bảng trống, tự động seed 3 `Categories` (`Điện tử`, `Gia dụng`, `Thực phẩm`) và 20 `Products` mẫu y hệt bản .NET.
- **API Endpoints:**
  1. `GET /api/inventory/product?searchName=...&category=...&pageNumber=1&pageSize=10`:
     - Trả về đúng cấu trúc phân trang: `{ "totalRecords", "pageNumber", "pageSize", "totalPages", "data": [...] }`.
  2. `GET /api/inventory/product/{id}`: Chi tiết sản phẩm.
  3. `POST /api/inventory/product` (`Admin, ThuKho`): Thêm sản phẩm, trả `201 Created`.
  4. `PUT /api/inventory/product/{id}` (`Admin, ThuKho`): Sửa sản phẩm, trả `204 No Content`.
  5. `DELETE /api/inventory/product/{id}` (`Admin, ThuKho`): Xóa sản phẩm, trả `204 No Content`.
  6. `POST /api/inventory/product/upload` (`Admin, ThuKho`, `multipart/form-data`): Lưu file ảnh (`.jpg, .jpeg, .png, .webp`, tối đa 5MB) vào thư mục `uploads/images/`, trả `{ "url": "/images/...", "message": "Upload ảnh thành công!" }`.
  7. `GET /api/inventory/stock`: Trả danh sách `[{ "id", "name", "category", "stock", "minStock", "isLowStock": (stock < minStock) }]`.
  8. `GET /api/inventory/history?limit=200`: Join `stock_transactions` và `products`, sắp xếp `transaction_date DESC`, trả danh sách gồm:
     `{ "id", "productId", "productName", "quantity", "unitPrice", "totalAmount", "supplierId", "type", "transactionType", "date", "transactionDate", "note" }`.
  9. `POST /api/inventory/import` (`Admin, ThuKho` - `@Transactional`):
     - Nhận `{ "code", "note", "supplierId", "items": [{ "productId", "quantity", "price" }] }`.
     - Lưu `ImportReceipt`, cộng `product.stock`, lưu `StockTransaction` (`IMPORT`).
     - Phát sự kiện `ImportCompletedEvent` sau khi transaction commit thành công (`@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)`) gửi tới RabbitMQ (`syncstock.exchange`, routing key `import.completed`), đảm bảo không gửi message nếu transaction bị rollback. Trả `{ "message": "Nhập kho thành công!", "receiptId": ... }`.
  10. `POST /api/inventory/export` (`Admin, ThuKho` - `@Transactional`):
      - Nhận `{ "code", "note", "reason", "items": [{ "productId", "quantity", "price" }] }`.
      - Kiểm tra nếu `product.stock < item.quantity` -> Ném lỗi `400 Bad Request` kèm thông báo `"Không đủ hàng: '<Tên SP>'. Tồn: <stock>, Yêu cầu: <quantity>."` và Rollback.
      - Trừ `product.stock` có bảo vệ Optimistic Locking (`@Version` trên bảng `products`). Nếu xảy ra xung đột khi xuất kho đồng thời, ném `ObjectOptimisticLockingFailureException` được `GlobalExceptionHandler` trả về `409 Conflict` kèm thông báo `"Xung đột dữ liệu do có thao tác cập nhật đồng thời. Vui lòng thử lại."`.
      - Lưu `StockTransaction` (`EXPORT`). Trả `{ "message": "Xuất kho thành công!", "receiptId": ... }`.

---

### 2.5. Service 4: `supplier-service` (Port `5003` - Database: `supplier_db`)
- **Bảng MySQL (Entities):**
  1. `suppliers` (Entity `SupplierInfo`): `id` (INT PK), `name` (VARCHAR(200) NOT NULL, Indexed), `contact_person` (VARCHAR(50)), `phone` (VARCHAR(20) - Regex `^(0\d{9}|\+84\d{9})# ĐẶC TẢ KỸ THUẬT HỆ THỐNG SYNCSTOCK (SPRING CLOUD MICROSERVICES + MYSQL)

## 1. Kiến trúc Hạ tầng & Cơ sở dữ liệu MySQL
- **Container `mysql` (Port `3306:3306`):** Khởi chạy cùng script `scripts/init-mysql.sql` tạo sẵn 3 Databases:
  1. `auth_db` (dành riêng cho `auth-service`)
  2. `warehouse_db` (dành riêng cho `inventory-service`)
  3. `supplier_db` (dành riêng cho `supplier-service`)
- **Container `rabbitmq` (Port `5672`, `15672`):** Hạ tầng Message Broker sẵn sàng cho các tác vụ bất đồng bộ.
- **Docker Compose Orchestration:** Toàn bộ quan hệ phụ thuộc (`depends_on`) giữa các services sử dụng `condition: service_healthy` kết hợp cùng endpoint kiểm tra sức khỏe Spring Boot Actuator (`/actuator/health`) qua `wget` (hoặc ping cho MySQL và RabbitMQ). Đảm bảo mọi dịch vụ thượng tầng chỉ khởi động và tiếp nhận lưu lượng khi các dịch vụ phụ thuộc đã sẵn sàng hoàn toàn.

---

## 2. Đặc tả Chi tiết Từng Microservice

### 2.1. Module `common-lib` (Thư viện dùng chung nội bộ)
- Chứa `JwtTokenProvider` và `OncePerRequestFilter` (`JwtAuthenticationFilter`):
  - Chỉ trích xuất JWT từ Header `Authorization: Bearer <token>`; không xác thực bằng cookie.
  - Xác thực chữ ký HMAC-SHA256, `issuer`, `audience`, `expiration`.
  - Đọc claim `userId`, `username`, `role` và nạp vào `SecurityContextHolder` với `SimpleGrantedAuthority(role)`.
- Chứa `GlobalExceptionHandler` (`@RestControllerAdvice`) chuẩn hóa phản hồi lỗi `400`, `401`, `403`, `404`, `500`.

---

### 2.2. Service 1: `api-gateway` (Port `5000`)
- **Công nghệ:** `spring-cloud-starter-gateway-mvc` (hoặc Reactive Gateway).
- **Cấu hình Routing (Thay thế `yarp.json`):**
  - `/api/auth/**` -> `http://localhost:5001` (Docker: `http://auth-service:8080`)
  - `/api/inventory/**` -> `http://localhost:5002` (Docker: `http://inventory-service:8080`)
  - `/api/supplier/**` -> `http://localhost:5003` (Docker: `http://supplier-service:8080`)
  - `/api/report/**` -> `http://localhost:5004` (Docker: `http://report-service:8080`)
  - `/api/chat/**` -> `http://localhost:5005` (Docker: `http://ai-service:8080`)
  - `/images/**` -> `http://localhost:5002` (Để hiển thị ảnh sản phẩm từ `inventory-service`).
- **CORS Config:** Quản lý tập trung CORS tại `api-gateway`. Cho phép origins `http://localhost:5173`, `http://127.0.0.1:5173`, `http://localhost:4173` (và biến môi trường `CORS_ALLOWED_ORIGINS`), methods `GET, HEAD, POST, PUT, PATCH, DELETE, OPTIONS`, headers `Authorization, Content-Type, Idempotency-Key`, `allowCredentials = false`. Origin phải là HTTP(S) cụ thể, không wildcard hoặc đường dẫn; request cross-origin ngoài allowlist bị từ chối trước khi chuyển tiếp. Nếu danh sách allowed origins bị rỗng hoặc không hợp lệ, ứng dụng sẽ fail-fast khi khởi động (`IllegalStateException`), ngăn chặn việc âm thầm chặn request từ frontend.

---

### 2.3. Service 2: `auth-service` (Port `5001` - Database: `auth_db`)
- **Kiến trúc & Bảo mật:** auth-service là dịch vụ nội bộ (internal microservice) chỉ nhận request được điều hướng từ `api-gateway` (hoặc mạng nội bộ Docker `syncstock-network`). CORS được vô hiệu hóa có chủ đích tại auth-service vì được quản lý tập trung tại `api-gateway` (ngăn lỗi duplicate `Access-Control-Allow-Origin` header phía frontend). Trong Docker Compose, cổng của service không expose trực tiếp ra ngoài host.
- **Bảng `users` (Entity `User`):**
  - `id`: INT AUTO_INCREMENT (PK)
  - `username`: VARCHAR(50) UNIQUE NOT NULL
  - `password_hash`: VARCHAR(255) NOT NULL
  - `role`: VARCHAR(20) NOT NULL DEFAULT `'ThuKho'` (Validate: `^(Admin|ThuKho|KeToan)$`)
  - `is_active`: BOOLEAN NOT NULL DEFAULT `true`
- **API Endpoints:**
  1. `POST /api/auth/register` (Public):
     - Kiểm tra trùng `username`.
     - Nếu bảng `users` chưa có bất kỳ `Admin` nào -> Bắt buộc tài khoản đầu tiên đăng ký phải có `role = "Admin"`.
     - Nếu đã có `Admin` -> Chỉ cho phép đăng ký `role = "ThuKho"`.
     - Mã hóa password bằng `BCryptPasswordEncoder`.
     - Trả về `200 OK`: `{ "message": "Đăng ký thành công", "user": { "id", "username", "role", "isActive" } }`.
  2. `POST /api/auth/login` (Public):
     - Nếu `!user.isActive` -> Trả `401 { "message": "Tài khoản đã bị khóa." }`.
     - Nếu sai mật khẩu -> Tăng `FailedLoginCount` trong `HttpSession`, trả `401 { "message": "Sai username hoặc password", "failedLoginCountInSession": failed }`.
     - Nếu đúng -> Reset `FailedLoginCount = 0`, sinh JWT (chứa claims: `sub`, `unique_name`, `userId`, `username`, `role`), không phát cookie xác thực, chỉ xóa cookie `access_token` cũ (`Max-Age=0`, HttpOnly, Path=/, SameSite=Lax, Secure theo `APP_COOKIE_SECURE`) và trả `200 OK`:
       `{ "token", "username", "role", "failedLoginCountInSession": 0 }`.
  3. `GET /api/auth/admin` (Authority: `Admin`), `GET /api/auth/warehouse` (`Admin, ThuKho`), `GET /api/auth/report` (`Admin, KeToan`): Các API probe kiểm tra quyền.
  4. **Quản lý User (`/api/auth/users` - Chỉ `Admin`):**
     - `GET /api/auth/users?role=...`: Danh sách user sắp xếp theo `username`.
     - `POST /api/auth/users`: Tạo user mới với role `ThuKho` hoặc `KeToan`, trả `201 Created`.
     - `PUT /api/auth/users/{id}/role`: Cập nhật role (`ThuKho` | `KeToan`).
     - `PATCH /api/auth/users/{id}/status`: Khóa/Mở khóa tài khoản (`{ "isActive": boolean }`).
     - `DELETE /api/auth/users/{id}`: Xóa user (Chặn không cho phép xóa chính `userId` đang đăng nhập), trả `204 No Content`.

---

### 2.4. Service 3: `inventory-service` (Port `5002` - Database: `warehouse_db`)
- **Các Bảng MySQL (Entities):**
  1. `categories`: `id` (INT PK), `name` (VARCHAR(100) NOT NULL).
  2. `products`: `id` (INT PK), `name` (VARCHAR(255) NOT NULL), `category` (VARCHAR(100) NOT NULL), `unit` (VARCHAR(50) NOT NULL), `stock` (INT NOT NULL DEFAULT 0), `min_stock` (INT NOT NULL DEFAULT 10), `image_url` (VARCHAR(500)), `version` (BIGINT `@Version`).
  3. `import_receipts`: `id` (INT PK), `code` (VARCHAR(50)), `note` (VARCHAR(500)), `supplier_id` (INT NULL), `import_date` (DATETIME(6) NOT NULL).
  4. `export_receipts`: `id` (INT PK), `code` (VARCHAR(50)), `reason` (VARCHAR(500)), `export_date` (DATETIME(6) NOT NULL).
  5. `stock_transactions`: `id` (INT PK), `product_id` (INT NOT NULL), `transaction_type` (VARCHAR(20) NOT NULL: `"IMPORT"` | `"EXPORT"`), `quantity` (INT NOT NULL), `unit_price` (DECIMAL(18,2) NOT NULL DEFAULT 0), `supplier_id` (INT NULL), `transaction_date` (DATETIME(6) NOT NULL), `note` (VARCHAR(500)).
- **Data Seeding (`CommandLineRunner`):** Nếu bảng trống, tự động seed 3 `Categories` (`Điện tử`, `Gia dụng`, `Thực phẩm`) và 20 `Products` mẫu y hệt bản .NET.
- **API Endpoints:**
  1. `GET /api/inventory/product?searchName=...&category=...&pageNumber=1&pageSize=10`:
     - Trả về đúng cấu trúc phân trang: `{ "totalRecords", "pageNumber", "pageSize", "totalPages", "data": [...] }`.
  2. `GET /api/inventory/product/{id}`: Chi tiết sản phẩm.
  3. `POST /api/inventory/product` (`Admin, ThuKho`): Thêm sản phẩm, trả `201 Created`.
  4. `PUT /api/inventory/product/{id}` (`Admin, ThuKho`): Sửa sản phẩm, trả `204 No Content`.
  5. `DELETE /api/inventory/product/{id}` (`Admin, ThuKho`): Xóa sản phẩm, trả `204 No Content`.
  6. `POST /api/inventory/product/upload` (`Admin, ThuKho`, `multipart/form-data`): Lưu file ảnh (`.jpg, .jpeg, .png, .webp`, tối đa 5MB) vào thư mục `uploads/images/`, trả `{ "url": "/images/...", "message": "Upload ảnh thành công!" }`.
  7. `GET /api/inventory/stock`: Trả danh sách `[{ "id", "name", "category", "stock", "minStock", "isLowStock": (stock < minStock) }]`.
  8. `GET /api/inventory/history?limit=200`: Join `stock_transactions` và `products`, sắp xếp `transaction_date DESC`, trả danh sách gồm:
     `{ "id", "productId", "productName", "quantity", "unitPrice", "totalAmount", "supplierId", "type", "transactionType", "date", "transactionDate", "note" }`.
  9. `POST /api/inventory/import` (`Admin, ThuKho` - `@Transactional`):
     - Nhận `{ "code", "note", "supplierId", "items": [{ "productId", "quantity", "price" }] }`.
     - Lưu `ImportReceipt`, cộng `product.stock`, lưu `StockTransaction` (`IMPORT`).
     - Phát sự kiện `ImportCompletedEvent` sau khi transaction commit thành công (`@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)`) gửi tới RabbitMQ (`syncstock.exchange`, routing key `import.completed`), đảm bảo không gửi message nếu transaction bị rollback. Trả `{ "message": "Nhập kho thành công!", "receiptId": ... }`.
  10. `POST /api/inventory/export` (`Admin, ThuKho` - `@Transactional`):
      - Nhận `{ "code", "note", "reason", "items": [{ "productId", "quantity", "price" }] }`.
      - Kiểm tra nếu `product.stock < item.quantity` -> Ném lỗi `400 Bad Request` kèm thông báo `"Không đủ hàng: '<Tên SP>'. Tồn: <stock>, Yêu cầu: <quantity>."` và Rollback.
      - Trừ `product.stock` có bảo vệ Optimistic Locking (`@Version` trên bảng `products`). Nếu xảy ra xung đột khi xuất kho đồng thời, ném `ObjectOptimisticLockingFailureException` được `GlobalExceptionHandler` trả về `409 Conflict` kèm thông báo `"Xung đột dữ liệu do có thao tác cập nhật đồng thời. Vui lòng thử lại."`.
      - Lưu `StockTransaction` (`EXPORT`). Trả `{ "message": "Xuất kho thành công!", "receiptId": ... }`.

---

), `email` (VARCHAR(150)), `address` (VARCHAR(300)), `is_active` (BOOLEAN DEFAULT true), `created_at` (DATETIME(6)), `total_transactions` (INT DEFAULT 0), `total_import_value` (DECIMAL(18,2) DEFAULT 0), `reliability_score` (DECIMAL(18,2) DEFAULT 0), `last_transaction_at` (DATETIME(6) NULL).
  2. `processed_events` (Entity `ProcessedEvent`): `receipt_id` (INT PK), `processed_at` (DATETIME(6) NOT NULL).
- **Idempotent RabbitMQ Consumer (`ImportEventConsumer`):** Lắng nghe hàng đợi `import.completed.queue`. Trước khi cập nhật giao dịch của nhà cung cấp, kiểm tra `processedEventRepository.existsById(receiptId)`. Nếu sự kiện đã được xử lý (trùng lặp do retry/redelivery), bỏ qua xử lý để đảm bảo tính Idempotency. Nếu chưa, cập nhật số liệu nhà cung cấp và lưu `ProcessedEvent`.
- **Seed Data:** Seed sẵn 2 nhà cung cấp mẫu (`Công ty ABC` - Hà Nội, `Công ty XYZ` - TP HCM).
- **API Endpoints:**
  - `GET /api/supplier?search=...`: Tìm kiếm và sắp xếp theo `name`.
  - `GET /api/supplier/{id}`: Chi tiết nhà cung cấp.
  - `POST /api/supplier` (`Admin, ThuKho`): Kiểm tra trùng tên, lưu mới, trả `201 Created`.
  - `PUT /api/supplier/{id}` (`Admin, ThuKho`): Cập nhật, trả `200 OK` kèm object supplier.
  - `DELETE /api/supplier/{id}` (`Admin, ThuKho`): Xóa, trả `204 No Content`.
  - `GET /api/supplier/analytics?limit=2000` (`Admin, ThuKho, KeToan`): Dùng `RestClient` gọi sang `inventory-service` (`GET /api/inventory/history?limit=...` kèm Bearer Token hiện tại) để tính toán `totalTransactions`, `totalImportValue`, `reliabilityScore` và cập nhật vào DB.

---

### 2.6. Service 5: `report-service` (Port `5004` - Stateless / Gọi `inventory-service`)
- **Quyền truy cập:** `@PreAuthorize("hasAnyAuthority('Admin', 'KeToan')")`.
- **Giao tiếp:** Dùng `RestClient` gọi `inventory-service` (`/api/inventory/stock` và `/api/inventory/history`) có đính kèm Bearer Token của request gốc.
- **API Endpoints:**
  1. `GET /api/report/stock`: Tổng hợp số lượng sản phẩm, tổng tồn kho, số sản phẩm sắp hết hàng (`isLowStock`).
  2. `GET /api/report/transactions?from=...&to=...&type=...&limit=200`: Lọc lịch sử giao dịch theo ngày và loại.
  3. `GET /api/report/business?from=...&to=...&top=10`: Tính doanh thu xuất kho (`EXPORT`), chi phí nhập kho (`IMPORT`), lợi nhuận gộp và Top sản phẩm xuất nhiều nhất.
  4. `GET /api/report/export/excel?from=...&to=...&reportType=inventory|inward|outward&format=xlsx|csv`: Dùng **Apache POI** (`XSSFWorkbook`) tạo file `.xlsx` hoặc xuất `.csv` trả về dạng `byte[]` với `Content-Disposition: attachment`.

---

### 2.7. Service 6: `ai-service` (Port `5005` - Stateless / Gọi `inventory-service` & Groq API)
- **Giao tiếp:**
  1. Dùng `RestClient` gọi `GET /api/inventory/stock` (chỉ truyền tiếp Bearer Token từ Header, không chuyển cookie thành Bearer).
  2. Dùng `RestClient` gọi `POST https://api.groq.com/openai/v1/chat/completions` với model `llama-3.1-8b-instant` và `Groq__ApiKey`.
- **API Endpoints:**
  - `POST /api/chat` & `POST /api/chat/ask`: Nhận `{ "message": "..." }`, trả `{ "answer": "..." }`.
  - `POST /api/chat/summary`: Tóm tắt tình hình kho 5-7 dòng, trả `{ "answer": "..." }`.

---

## 3. Tự Động Hóa & Tích Hợp Liên Tục (CI/CD Pipeline)
- **GitHub Actions Workflow (`.github/workflows/ci.yml`):**
  - Kích hoạt tự động khi `push` hoặc tạo `pull_request` trên mọi nhánh (`"**"`).
  - **Job Backend:** Chạy trên `ubuntu-latest`, thiết lập Java 21 (Temurin), cấp quyền thực thi cho `./mvnw`, chạy `./mvnw clean verify -B` (chạy toàn bộ Unit Tests và Integration Tests Testcontainers cho MySQL và RabbitMQ).
  - **Cổng nghiệm thu migration:** kiểm tra image ghim và Docker trước Maven; yêu cầu report thực chạy của ba module có migration và mọi lớp container, lỗi khi thiếu report/failed/error/skipped. Lưu schema metadata DB trống để đối chiếu; CI không chứng nhận DB cũ nếu chưa có dump hợp lệ và biên bản theo `docs/MIGRATION_CHECKS.md`.
  - **Job Frontend:** Chạy trên `ubuntu-latest`, thiết lập Node.js 20, chạy `npm ci` và `npm run build` kiểm tra tính toàn vẹn của ứng dụng React/Vite.
