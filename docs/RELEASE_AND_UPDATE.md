# Phát hành và cập nhật DICHVIDEO

## Cơ chế trong ứng dụng

- App gọi GitHub Releases API của repo `longtb2-coder/Dichvideo`.
- Release mới cần có tag phiên bản dạng `v1.0.1` (hoặc `1.0.1`) và asset APK tên chính xác `DICHVIDEO.apk`.
- App tải APK bằng Android Download Manager, sau đó mở trình cài đặt hệ thống. Android yêu cầu người dùng xác nhận; ứng dụng không thể cài âm thầm trên máy Android thông thường.
- Cập nhật đè giữ dữ liệu khi `applicationId` và chữ ký APK không đổi.

## Cực kỳ quan trọng: khóa ký

Không được đổi `applicationId` `com.longkaka.dichvideo` sau khi phát hành bản chính thức. Mọi APK cập nhật cần được ký bằng cùng một keystore/alias. Giữ bản sao keystore và mật khẩu ở nơi an toàn; không đưa keystore hoặc mật khẩu vào repo.

APK debug dùng khóa debug của máy build. Do GitHub Actions runner mới có thể tạo khóa debug khác mỗi lần, APK debug từ các lần chạy khác nhau không được xem là kênh cập nhật ổn định. Hãy phát hành bản chính thức bằng khóa ký cố định.

## Quy trình Release

1. Tăng `versionCode` và `versionName` trong `app/build.gradle.kts`.
2. Build APK release bằng keystore ổn định.
3. Tạo GitHub Release với tag, ví dụ `v1.0.1`.
4. Đính kèm APK có tên `DICHVIDEO.apk`.
5. Mở ứng dụng, chọn **Kiểm tra cập nhật**, tải và xác nhận cài đặt.

## GitHub Actions

Workflow `Android CI` build debug APK cho kiểm tra và lưu dưới dạng artifact. Khi phát hành, cần cấu hình signing secrets và workflow phát hành APK ký đúng khóa. Không bật phát hành APK release chưa ký.

## Thiết lập ký bản cập nhật (làm một lần)

GitHub Actions cần 4 repository secrets để ký APK với cùng một khóa:

- `DICHVIDEO_KEYSTORE_BASE64`: nội dung file keystore được mã hóa Base64.
- `DICHVIDEO_STORE_PASSWORD`: mật khẩu keystore.
- `DICHVIDEO_KEY_ALIAS`: alias của khóa.
- `DICHVIDEO_KEY_PASSWORD`: mật khẩu khóa.

Thêm trong GitHub: **Settings → Secrets and variables → Actions → New repository secret**. Tạo keystore mới và giữ bản sao ngoại tuyến an toàn. Không gửi keystore/mật khẩu trong chat, không commit chúng vào repo. Nếu chưa cấu hình secrets, workflow phát hành sẽ dừng thay vì tạo APK không thể cập nhật.

**Lần cài đầu:** APK debug từ CI chỉ để thử nghiệm. Bản cài đầu tiên dùng lâu dài phải là APK release đã ký bằng keystore cố định; sau đó mọi Release dùng cùng khóa sẽ cập nhật đè được.
