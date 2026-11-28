# DICHVIDEO AI

Ứng dụng Android chuyên chuyển thể video phim Trung Quốc sang tiếng Việt. Dự án được phát triển theo từng mô-đun, ưu tiên công cụ miễn phí/mã nguồn mở và xử lý theo tiến trình.

## Trạng thái

Đây là **bộ khung Android ban đầu**. Các chức năng dịch phim, OCR, phục hồi nền, TTS và đồng bộ phụ đề sẽ được tích hợp theo từng mô-đun; chưa được coi là hoàn tất trong bản khung này.

## Cập nhật trong ứng dụng

Ứng dụng kiểm tra GitHub Releases tại `longtb2-coder/Dichvideo`. Khi có Release mới kèm APK, màn hình cập nhật sẽ cho phép tải APK và mở trình cài đặt Android để cập nhật đè lên bản hiện tại. Android yêu cầu người dùng xác nhận cài đặt.

Để cập nhật đè được, các bản APK phải dùng cùng `applicationId` và cùng khóa ký. Không commit keystore/khóa bí mật vào repo. Xem `docs/RELEASE_AND_UPDATE.md`.

## Build

Mở repo bằng Android Studio hoặc dùng GitHub Actions workflow `Android CI` để build debug APK. Workflow tải APK làm artifact.

## Phiên bản

Mã phiên bản được quản lý tại `app/build.gradle.kts`. Mỗi bản phát hành tăng `versionCode`; tạo GitHub Release và đính kèm APK có tên `DICHVIDEO.apk`.

## Nghiên cứu tham khảo

Danh sách phần mềm, dự án mã nguồn mở và quyết định tích hợp được ghi tại [`docs/REFERENCE_RESEARCH.md`](docs/REFERENCE_RESEARCH.md). Đây là tài liệu nghiên cứu; các mô hình và thư viện chỉ được tích hợp sau khi kiểm tra giấy phép và thử nghiệm thực tế.
