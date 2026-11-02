# Runtime và nghiệm thu migration (MAP mục 10)

## Phiên bản cố định

| Nơi | MySQL | RabbitMQ |
| --- | --- | --- |
| Compose (kể cả dev override kế thừa) | `8.0.33` | `3.13.7-management` |
| Testcontainers / test Docker CLI | `8.0.33` | `3.13.7-management` |
| CI pre-pull và kiểm tra policy | `8.0.33` | `3.13.7-management` |

Giữ MySQL đúng phiên bản bộ test hiện có, không tự nâng major/minor. RabbitMQ ghim
patch 3.13.7 của nhánh 3.13 mà test đã dùng. Đây là mốc tương thích của task,
không phải khẳng định hai phiên bản còn được hỗ trợ hoặc đã kiểm toán bảo mật.
Nguồn: [MySQL 8.0.33](https://dev.mysql.com/doc/relnotes/mysql/8.0/en/news-8-0-33.html),
[RabbitMQ 3.13.7](https://github.com/rabbitmq/rabbitmq-server/blob/main/release-notes/3.13.7.md).
Không chạy tag động. Không chạy Compose với volume hiện có để kiểm thử task này:
volume có thể đã được mở bằng MySQL mới hơn; đổi tag không phải thủ tục downgrade.

## DB trống và CI

Chạy từ root bằng Java 21, Docker đang chạy:

Testcontainers 1.20.4 được giữ nguyên dependency. Hai module có Testcontainers dùng
`src/test/resources/docker-java.properties` với `api.version=1.44` để tương thích
Docker Engine 29 (yêu cầu Engine 25+). Test storage của inventory ghim digest base
Java đã có trên máy thay vì chạy tag động; không đổi Dockerfile ứng dụng.

```powershell
node --test .github/workflows/check-infra.test.cjs
node .github/workflows/check-infra.cjs versions
.\mvnw.cmd -pl auth-service,inventory-service,supplier-service -am clean test
.\mvnw.cmd -pl auth-service,inventory-service,supplier-service -am clean verify -B
node .github/workflows/check-infra.cjs reports
```

`MySqlMigrationTest` ở từng module chỉ tạo container MySQL ghim phiên bản, tmpfs,
cổng ngẫu nhiên trên loopback. Flyway clean chỉ áp dụng DB tạm do chính test tạo;
không nhận URL DB ngoài, không gắn/xóa volume Compose. Docker thiếu là lỗi test.
Test kiểm tra migration tới auth V3 / inventory V7 / supplier V3, validate checksum,
chạy lại không có migration, một số metadata/ràng buộc thực thi, từ chối schema
không rỗng khi chưa duyệt baseline và chứng minh baseline V1 không tạo bảng V1.
Các test Hibernate/MySQL hiện có kiểm tra `ddl-auto=validate`; nó không thay thế
đối chiếu UNIQUE, CHECK hay index. Test H2 chỉ bổ sung bằng chứng.

Mỗi module xuất `target/migration-schema.tsv`: toàn bộ cột, kiểu đầy đủ, nullability,
default, charset/collation, thứ tự/prefix/expression/visibility của index, UNIQUE,
CHECK cùng trạng thái enforced và khóa ngoại. Chỉ chứa metadata DB tổng hợp mới.
CI kiểm tra Docker, version policy, yêu cầu report của từng lớp container và ba
lớp migration; báo lỗi khi thiếu report, không có test chạy, failed/error/skipped.
CI lưu report và schema reference; CI không tự tải hay phục hồi dump legacy.
Test preflight chạy SQL trên schema tạm có ràng buộc cố tình bị bỏ, xác nhận rule
được sinh từ reference vẫn phát hiện dữ liệu vi phạm NOT NULL/UNIQUE/CHECK phù hợp
từng module. Đây là fixture tổng hợp, không phải dump legacy đã được nghiệm thu.

## DB cũ: cổng nghiệm thu bắt buộc

Kết quả local ngày 2026-11-02 (Java 21, Docker 29.8.1):

- Hai lượt `clean test` trước khi hoàn tất phát hiện lỗi Docker API, sau đó lỗi
  escape `CHECK_CLAUSE` của preflight; các lỗi này đã được sửa, không bỏ test.
- Chạy hẹp `MySqlMigrationTest` cả ba module: 12 passed, 0 failed/error/skipped.
- `clean verify -B` với `-pl auth-service,inventory-service,supplier-service -am`:
  common-lib 34, auth 68, inventory 182, supplier 53; tổng 337 passed,
  0 failed/error/skipped. Kiểm tra report bắt buộc bằng `check-infra.cjs reports`
  passed. Hai unit test guard CI và đối chiếu image cũng passed.
- Kết quả trên working tree có ba sửa test tồn tại từ trước; các sửa đó được giữ
  ngoài commit của task. CI trên GitHub chưa được chạy; không suy diễn kết quả
  local thành xác nhận môi trường CI hay schema legacy.

**CHƯA nghiệm thu: chưa được cung cấp dump/bản sao đã loại dữ liệu nhạy cảm.**
Fixture V1 do test dựng không đại diện schema/dữ liệu triển khai. Không có kết luận
tương thích DB cũ từ kết quả DB trống hoặc từ baseline thành công.

Khi chủ sở hữu cung cấp dump hợp lệ, thực hiện riêng từng module:

1. Ghi nhận mã định danh/hash dump, phiên bản MySQL nguồn, schema nguồn, Flyway
   history (có/không, version/checksum/success), số dòng; không ghi nội dung dòng,
   thông tin xác thực hoặc dump vào Git/CI artifact. Chỉ dùng dump đã được cung cấp,
   không tự kết nối, lấy dump hoặc đọc volume của DB thật.
2. Tạo container mới `mysql:8.0.33`, tmpfs và cổng loopback ngẫu nhiên như test.
   Không dùng tên container/volume Compose. Nếu MySQL nguồn mới hơn hoặc dump không
   khôi phục được ở phiên bản này: dừng nghiệm thu; không gắn datadir để downgrade.
   Kiểm tra dump chỉ tác động schema trong container tạm, không chứa tài khoản,
   plugin, replication hoặc câu lệnh ngoài phạm vi trước khi restore bằng stdin
   của `docker exec -i <container-tạm> mysql`. Không đưa mật khẩu vào dòng lệnh.
3. Trong cùng container, tạo `migration_reference`, chạy toàn bộ Flyway của đúng
   module từ DB trống (`baselineOnMigrate=false`). Khôi phục dump vào schema khác
   trên **hai bản sao tạm độc lập**: một giữ nguyên để đối soát, một để nâng cấp.
   Thực thi Flyway qua classpath build của module bằng Java/Flyway API như trong
   `MySqlMigrationTest`, không khởi động nghiệp vụ/seeder/consumer để migrate.
   Với dump chưa có history, dựng thêm schema trống `migration_v1_reference` bằng
   cùng Flyway API nhưng `.target("1")`; dùng mốc này để xét đủ V1 trước baseline,
   giữ `migration_reference` ở latest cho bước đối chiếu sau nâng cấp.
4. Trên bản sao trước nâng cấp, xuất metadata bằng năm SELECT đầu của
   `.github/workflows/migration-preflight.sql` (đổi `USE` giữa reference/candidate),
   ghi nhận chênh lệch theo từng version còn pending. Kiểm tra thiếu bảng/cột,
   COLUMN_TYPE (độ dài/precision/scale/unsigned), nullability/default, collation,
   index (thứ tự cột/prefix/expression/unique), PK/UNIQUE/CHECK/enforced và FK.
   Giữ đầu ra theo thứ tự, diff metadata; không kết luận tương đương chỉ vì JPA boot.
5. Chạy phần sinh SELECT của file SQL trên bản sao và **thực thi từng SELECT sinh
   ra** trên candidate. Nó kiểm tra NOT NULL, nhóm trùng PK/UNIQUE theo collation
   MySQL, mọi biểu thức CHECK và khóa ngoại mồ côi của reference, kể cả ràng buộc
   candidate chưa có hoặc dump được restore với `FOREIGN_KEY_CHECKS=0`.
   Lỗi thiếu bảng/cột hoặc lỗi SQL là blocker, không phải số vi phạm bằng 0.
   Cột chỉ được tạo/backfill bởi migration pending phải được ghi nhận ở bước này
   và kiểm lại sau migration; không coi đó là tương thích trước nâng cấp.
   Kiểm tra riêng `products.version` thiếu/NULL theo hợp đồng hiện tại: V1 cho
   phép NULL, nên không tự điền 0 hoặc đổi NOT NULL trong task này. Kiểm kê số
   dòng, NULL version, stock âm, code trùng; V6 sinh SKU, V7 có thể giữ liên kết NULL
   khi thiếu bằng chứng, cần danh sách đối soát nội bộ đã ẩn dữ liệu nhạy cảm.
6. Nếu chưa có history: mặc định runtime `baseline-on-migrate=false` phải từ chối
   DB không rỗng. Chỉ sau đối chiếu schema V1 đầy đủ và duyệt các khác biệt mới
   bật `SPRING_FLYWAY_BASELINE_ON_MIGRATE=true` cho lần nâng cấp trên **bản sao**,
   baseline version 1 rồi áp dụng V2 trở đi. Nếu đã có history, giữ history,
   validate version/checksum và migrate bình thường; không tự baseline/repair.
7. Sau migrate, Flyway validate; xuất lại metadata và diff với reference mới.
   Thực thi lại mọi SELECT vi phạm, yêu cầu 0; chạy JPA validate với kết nối bản sao
   và tắt mọi tác vụ ghi nền/seeder. Chạy lại migrate, yêu cầu 0 migration mới.
   So số dòng và đối chiếu giá trị cột cũ bằng khóa chính giữa hai bản sao (chỉ
   xuất số lượng khác biệt), xác minh backfill riêng cho SKU/liên kết V7. Số dòng
   bằng nhau không chứng minh bảo toàn nội dung. Khác biệt phải có giải thích và
   quyết định, không sửa dữ liệu để test xanh.
8. MySQL DDL có thể commit từng lệnh: nếu lỗi giữa migration, lưu bằng chứng schema,
   history và vi phạm; không chạy clean/repair/baseline để bỏ lỗi. Hủy **container
   tạm do quy trình tạo**, phục hồi lại dump vào container tạm mới rồi thử phương
   án đã duyệt. Không dùng `down -v`, xóa volume hay reset DB thật. Kiểm chứng khôi
   phục bản sao trước khi chủ sở hữu xét cho phép nâng cấp DB thật ở task riêng.

Biên bản nghiệm thu phải ghi: hash dump, phiên bản nguồn/đích, trước/sau history,
metadata diff từng hạng mục, số vi phạm từng rule, đối soát nội dung/số dòng,
kết quả validate/JPA/test thực chạy và diễn tập restore. Thiếu bất kỳ bằng chứng
nào thì phần DB cũ vẫn **CHƯA nghiệm thu**. Giữ dump và kết quả có thể nhạy cảm
ngoài repo; chỉ lưu trạng thái và thống kê đã loại dữ liệu nhạy cảm.
