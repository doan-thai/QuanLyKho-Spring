# Kiểm chứng cuối toàn dự án — 2026-11-02

## Phạm vi và nguồn bằng chứng

Chỉ đối chiếu tài liệu và cơ chế kiểm chứng. Không sửa chức năng, API, dependency,
không đọc `.env`, không triển khai hoặc thao tác DB/volume thật. Đọc AGENTS.md và
docs/MAP.md trước khi kiểm tra; MAP là bản đối chiếu tĩnh cũ, không phải trạng thái
nghiệm thu hiện tại. Đã xác nhận SPEC bị chèn lặp nội dung giữa mô tả phone của NCC
và còn mô tả hành vi cũ; bỏ khối lặp và đối chiếu lại các mục liên quan.

Working tree có sẵn ba thay đổi test: AfterCommitEventPublishingIntegrationTest,
ConcurrentStockExportIntegrationTest, ConsumerDuplicateMessageIntegrationTest.
Các thay đổi đó được giữ nguyên, không đưa vào commit này. Kết quả local áp dụng
cho working tree có các thay đổi này, không tự chứng nhận checkout sạch của commit.
AGENTS.md và tài liệu báo cáo chưa tracked cũng không đưa vào commit.

Java 21.0.9, Docker Engine 29.8.1. MySQL 8.0.33 và RabbitMQ 3.13.7-management
trong container tạm do test tạo. Lượt sandbox ban đầu bị chặn Docker và npm EPERM;
đã chạy lại với quyền truy cập môi trường phù hợp. Hai lệnh Maven có lần khởi chạy
chồng nhau ban đầu đã dừng; chỉ lấy bằng chứng từ các lượt hoàn chỉnh chạy tuần tự.
Log giữ ngoài Git, chỉ hiển thị tối đa 60 dòng cuối, che giá trị password khi xem.

## Kết quả lệnh

Số liệu lấy từ report thực chạy, không dùng số của task cũ.
Surefire chạy cả unit và integration trong phase test; không cộng clean test với
clean verify thành hai tập test khác nhau. Không có bằng chứng Failsafe riêng.

Quy ước phân loại: integration gồm lớp trong package integration/migration/repository,
lớp *MigrationTest và lớp có SpringBootTest, DataJpaTest, WebMvcTest, Testcontainers
hoặc ContextConfiguration. Nhóm còn lại là unit/component (kể cả HTTP giả lập và
kiểm tra cấu hình tĩnh). Vì vậy integration bao gồm H2 và Spring MVC slice,
không đồng nghĩa tất cả đều chạy MySQL/RabbitMQ hoặc E2E.

| Lệnh | Unit/component passed | Integration passed | Failed / error / skipped | Kết quả |
| --- | ---: | ---: | --- | --- |
| `.\mvnw.cmd clean test` | 225 | 187 | 0 / 0 / 0 | BUILD SUCCESS, 12:46 phút |
| `.\mvnw.cmd clean verify -B` | 225 | 187 | 0 / 0 / 0 | BUILD SUCCESS, 13:12 phút |
| `npm ci` (frontend) | Không áp dụng | Không áp dụng | Không áp dụng | Exit 0; 639 packages được cài |
| `npm run build` (frontend) | Không áp dụng | Không áp dụng | Không áp dụng | Exit 0; Vite build thành công |
| `node --test .github/workflows/check-infra.test.cjs` | 2 | Không áp dụng | 0 / 0 / 0 | Passed |
| `node .github/workflows/check-infra.cjs versions` | Không áp dụng | Không áp dụng | Không áp dụng | Passed |
| `node .github/workflows/check-infra.cjs reports` sau clean test | Không áp dụng | Không áp dụng | Không áp dụng | Passed; container/migration không thiếu/skip |
| `node .github/workflows/check-infra.cjs reports` sau clean verify | Không áp dụng | Không áp dụng | Không áp dụng | Passed; container/migration không thiếu/skip |

Lượt clean test hoàn tất 21:38:30 giờ Việt Nam ngày 2026-11-02, tổng 412 testcase.
Các số này là ảnh chụp kết quả của lượt chạy, không phải số test cố định của dự án.
Lượt clean verify hoàn tất 21:52:16 cùng ngày, tổng 412 testcase. Đối chiếu hai
snapshot thuộc tính report Surefire: danh sách lớp, tên testcase và số tests,
failures, errors, skipped khớp hoàn toàn. Hai lượt không có test bị bỏ qua.
Không đọc/in nội dung report của các testcase passed; chỉ trích thuộc tính tổng
và tên testcase để đối chiếu. Không có test lỗi cần đọc báo cáo chẩn đoán.

Chi tiết cả hai lượt theo module (mọi failure/error/skipped đều 0):

| Module | Unit/component passed | Integration passed | Tổng |
| --- | ---: | ---: | ---: |
| common-lib | 34 | 0 | 34 |
| api-gateway | 24 | 1 | 25 |
| auth-service | 42 | 26 | 68 |
| inventory-service | 63 | 119 | 182 |
| supplier-service | 22 | 31 | 53 |
| report-service | 14 | 6 | 20 |
| ai-service | 26 | 4 | 30 |
| Tổng | 225 | 187 | 412 |

## Đối chiếu ca nghiệm thu

| Ca | Đã triển khai (đối chiếu mã) | Đã kiểm chứng bằng clean test (passed), trừ dòng DB cũ | Giới hạn nghiệm thu |
| --- | --- | --- | --- |
| Xuất đồng thời | Product @Version, transaction rollback khi xung đột/thiếu tồn | ConcurrentStockExportIntegrationTest | 10 luồng, kiểm tồn và số thành công; không thay thử tải hoặc ép mọi lịch xen kẽ |
| Phiếu lỗi | Transaction chứa phiếu, tồn, history, idempotency và outbox nhập | ReceiptIdempotencyIntegrationTest/ReceiptIdempotencyH2Test kế thừa ReceiptIdempotencyContract; ImportValidationMySqlTest; ImportOutboxIntegrationTest | Có lỗi dòng sau và lỗi sau ghi outbox; không tuyên bố diễn tập mọi sự cố tiến trình |
| Request trùng | Khóa theo user/operation/UUID, replay response, xung đột nội dung, hết hạn 7 ngày | ReceiptIdempotencyIntegrationTest và H2 contract | Khóa mới/hết hạn có thể tạo phiếu mới; không bảo vệ retry tùy ý không dùng cùng khóa |
| Broker lỗi/phục hồi | Outbox trước commit, confirm/return, retry/lease, FAILED sau giới hạn | ImportOutboxIntegrationTest; OutboxReplayIntegrationTest | stop_app/start_app và mô phỏng crash giữa ACK/SENT; không phải DR/mất toàn bộ broker storage |
| Consumer đồng thời/sai thứ tự | Khóa DB, marker/contribution nguyên tử, lastTransactionAt lấy max | SupplierAggregationIntegrationTest; ConsumerDuplicateMessageIntegrationTest; AnalyticsRebuildIntegrationTest | Concurrent aggregation gọi consumer trực tiếp trên MySQL; không phải thử tải nhiều replica triển khai |
| Report nhiều trang | Duyệt đủ trang, lọc trước phân trang, business/export không bị limit hiển thị | InventoryReportClientTest; ReportServiceTest; ReportHistoryRepositoryTest | HTTP giả lập + fixture 151 sản phẩm/1201 dòng, kiểm CSV/XLSX; chưa chạy E2E UI qua gateway; không có snapshot xuyên trang |
| Mốc ngày Việt Nam | BusinessTime Asia/Ho_Chi_Minh, local DATETIME(6), cận cuối ngày microsecond | BusinessTimeTest; ReceiptTimeTest; HistoryTimeMySqlTest; ReportTimeTest | Test JVM UTC và round-trip DB; không chứng minh dữ liệu lịch sử cũ đã đúng múi giờ |
| Thu hồi quyền | jti/tokenVersion, auth DB, remote validation/cache tối đa 30 giây | SessionRevocationIntegrationTest; SessionRevocationTest; SessionValidationConfigurationTest | Khóa/role/xóa/logout, hai filter giả lập replica và clock cache; chưa triển khai nhiều replica thật |
| Migration DB trống | Flyway auth V3, inventory V7, supplier V3, baseline mặc định false | MySqlMigrationTest ở ba module; các test constraint/liên kết dòng phiếu | Container tổng hợp; metadata/reference không chứng nhận DB triển khai |
| Migration bản sao DB cũ | Có quy trình preflight/nâng cấp/đối soát trong MIGRATION_CHECKS.md | Fixture legacy tổng hợp trong test | CHƯA KIỂM CHỨNG: chưa có dump/bản sao được cung cấp; không tìm/đọc DB thật |

Các lớp trong ma trận (trừ dòng DB cũ) đã passed ở cả hai lượt hoàn chỉnh,
failures/errors/skipped đều bằng 0. Tên test hoặc mã nguồn một mình không được
coi là bằng chứng đã chạy. Số liệu ở bảng kết quả lệnh là căn cứ chốt.

## CI không xanh vì bỏ qua integration

Workflow backend kiểm tra Docker và pull image ghim trước Maven, chạy clean verify,
sau đó luôn chạy `node .github/workflows/check-infra.cjs reports` với `if: always()`.
Guard kiểm report của auth/inventory/supplier; yêu cầu report migration và lớp dùng
Testcontainers/DockerClientFactory/AdminBootstrapTransactionTest, từ chối thiếu
report, không có test, failures/errors/skipped khác 0 hoặc testcase skipped.
Ba lớp cũ có disabledWithoutDocker=true vẫn không thể làm bước guard xanh nếu skip.
Đã chạy hai regression test của guard: cả hai passed, skipped 0; policy image passed.
Guard reports cũng passed riêng sau mỗi lượt Maven hoàn chỉnh. Kiểm tra cấu trúc
SPEC (mỗi mục dịch vụ xuất hiện một lần, đủ nhãn trạng thái, liên kết tài liệu tồn
tại) và git diff --check đều passed.
Không thay workflow hoặc nới kiểm tra vì cơ chế hiện có đáp ứng việc chống skip này.
Không truy cập/chạy GitHub Actions trong task này; local guard passed không chứng
nhận một run CI từ xa, và guard không chứng minh mọi kịch bản nghiệp vụ đều có test.

## Giới hạn và task riêng

- Backup/restore: có hướng dẫn và backup generation khi rebuild analytics, chưa có
  diễn tập restore toàn hệ thống gồm MySQL, ảnh và broker; chưa chốt RPO/RTO.
- Kiểm kê: chưa nghiệm thu quy trình chốt tồn, chênh lệch, điều chỉnh và audit.
- Trả hàng/hủy/đảo phiếu: liên kết dòng V7 là nền dữ liệu, chưa nghiệm thu luồng đảo
  nghiệp vụ. Dòng legacy chưa liên kết đủ không được tự suy diễn để đảo.
- Đơn vị thập phân/quy đổi: stock/quantity Integer; chưa hỗ trợ lượng lẻ hoặc quy đổi.
- Tải hệ thống: test concurrency nhỏ không chứng nhận throughput, latency, dung lượng
  tối đa, backlog hoặc hành vi nhiều replica dưới tải dài hạn.
- Dữ liệu cũ: chưa có dump hợp lệ, chưa nghiệm thu nâng cấp/bảo toàn dữ liệu/restore
  và chưa chứng minh timezone lịch sử. Theo cổng nghiệm thu MIGRATION_CHECKS.md.
- Frontend: npm ci thành công nhưng báo 36 vulnerabilities (2 low, 15 moderate,
  18 high, 1 critical). Chưa phân tích đường khai thác, cần task dependency riêng;
  không tự npm audit fix. Build có cảnh báo CSS @custom-variant/@utility và bundle
  vượt 500 kB; build passed không chứng minh giao diện chạy đúng trên trình duyệt.
- Vòng đời test: lượt clean test ghi thông báo Surefire phải kết thúc fork JVM
  sau 30 giây chờ System.exit(0) ở inventory, dù các testcase không lỗi/skipped.
  Cũng thấy scheduler thử kết nối DB sau khi container của lớp trước đã dừng.
  Chưa xác định nguyên nhân thread giữ JVM hoặc ảnh hưởng trên CI; tách task
  kiểm tra shutdown/context/container, không tăng timeout hay tắt kiểm tra để xanh.
- Frontend không khai báo script test trong package.json; task này chỉ kiểm chứng
  cài dependency/build, không tuyên bố đã chạy unit test hoặc browser test frontend.

Các phần chưa nghiệm thu ở trên ngoài phạm vi sửa chức năng của task cuối này.
