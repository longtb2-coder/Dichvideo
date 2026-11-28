# DICHVIDEO AI

Ứng dụng Android chuyên chuyển thể video phim Trung Quốc sang tiếng Việt. Dự án được phát triển theo từng mô-đun, ưu tiên công cụ miễn phí/mã nguồn mở và xử lý theo tiến trình.

## Trạng thái phát triển

- Nền Android, chọn video và cơ chế cập nhật trong ứng dụng đã có.
- OCR tiếng Trung trên khung hình bằng ML Kit đã được tích hợp vào luồng chọn video.
- Đã bổ sung theo dõi vùng chữ theo thời gian: gom các lần OCR gần nhau theo vị trí, nội dung và thời gian; lưu từng bounding box của track vào báo cáo JSON.
- Unit tests cho gom track được đưa vào CI.
- **Chưa có xóa chữ/inpainting, dịch lời thoại, TTS, phụ đề hoặc xuất video dịch.** Chưa gọi mô-đun OCR là hoàn thiện cho tới khi thử với video phim thật.

## Ba chức năng chính

Ứng dụng được tổ chức thành ba mô-đun độc lập: **Dịch video**, **Tách video**, và **Ghép video**. Tách/ghép cũng có thể dùng để chia phim dài thành các phần, xử lý từng phần rồi ghép lại theo đúng thứ tự gốc. Thiết kế chi tiết, điều kiện tương thích và tiêu chí kiểm thử nằm tại [`docs/VIDEO_SPLIT_MERGE_DESIGN.md`](docs/VIDEO_SPLIT_MERGE_DESIGN.md). Hiện phần tách/ghép đang ở giai đoạn thiết kế, chưa tuyên bố đã xuất video thực tế.

## Cập nhật trong ứng dụng

Ứng dụng kiểm tra GitHub Releases tại `longtb2-coder/Dichvideo`. Khi có Release mới kèm APK, màn hình cập nhật sẽ cho phép tải APK và mở trình cài đặt Android để cập nhật đè lên bản hiện tại. Android yêu cầu người dùng xác nhận cài đặt.

Để cập nhật đè được, các bản APK phải dùng cùng `applicationId` và cùng khóa ký. Không commit keystore/khóa bí mật vào repo. Xem `docs/RELEASE_AND_UPDATE.md`.

## Build

Mở repo bằng Android Studio hoặc dùng GitHub Actions workflow `Android CI` để build debug APK. Workflow tải APK làm artifact.

## Phiên bản

Mã phiên bản được quản lý tại `app/build.gradle.kts`. Mỗi bản phát hành tăng `versionCode`; tạo GitHub Release và đính kèm APK có tên `DICHVIDEO.apk`.

## Nghiên cứu tham khảo

Danh sách phần mềm, dự án mã nguồn mở và quyết định tích hợp được ghi tại [`docs/REFERENCE_RESEARCH.md`](docs/REFERENCE_RESEARCH.md). Đây là tài liệu nghiên cứu; các mô hình và thư viện chỉ được tích hợp sau khi kiểm tra giấy phép và thử nghiệm thực tế.\n\nThiết kế xóa chữ và phục hồi nền (mask theo nét chữ, temporal background exposure, inpainting, giới hạn giấy phép) được ghi tại [`docs/MASK_RESTORATION_DESIGN.md`](docs/MASK_RESTORATION_DESIGN.md).
