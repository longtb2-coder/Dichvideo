# DICHVIDEO AI

Ứng dụng Android chuyên chuyển thể video phim Trung Quốc sang tiếng Việt. Dự án được phát triển theo từng mô-đun, ưu tiên công cụ miễn phí/mã nguồn mở và xử lý theo tiến trình.

## Trạng thái phát triển

- Nền Android, chọn video và cơ chế cập nhật trong ứng dụng đã có.
- OCR tiếng Trung trên khung hình bằng ML Kit đã được tích hợp vào luồng chọn video.
- Đã bổ sung theo dõi vùng chữ theo thời gian: gom các lần OCR gần nhau theo vị trí, nội dung và thời gian; lưu từng bounding box của track vào báo cáo JSON.
- Unit tests cho gom track được đưa vào CI.
- **Chưa có xóa chữ/inpainting, dịch lời thoại, TTS, phụ đề hoặc xuất video dịch.** Chưa gọi mô-đun OCR là hoàn thiện cho tới khi thử với video phim thật.

## Ba chức năng chính

Ứng dụng được tổ chức thành ba mô-đun độc lập: **Dịch video**, **Tách video**, và **Ghép video**. Bộ xử lý Android-native `MediaExtractor`/`MediaMuxer` và luồng giao diện tách/ghép đã được thêm vào repo. Tách dùng điểm bắt đầu/kết thúc theo giây; ghép chọn nhiều clip theo thứ tự chọn. Chỉ remux định dạng/track tương thích; chưa tự chuyển mã clip không tương thích. Đầu ra hiện nằm trong thư mục Movies riêng của app (`Android/data/.../files/Movies`). **Chưa xác nhận build CI hoặc kiểm thử phát đầu ra trên thiết bị**, vì vậy chưa coi tách/ghép là đã kiểm chứng hoàn toàn.

Mô-đun **Dịch video** hiện mới có OCR và theo dõi vùng chữ; xóa chữ/inpainting, nhận diện lời thoại, dịch, TTS, phụ đề đồng bộ và xuất video dịch vẫn chưa được triển khai.

## Xử lý dưới nền

Quét OCR một tập/nhiều tập, tách và ghép video hiện được đưa vào WorkManager theo hàng đợi tuần tự, dùng foreground notification để tiếp tục khi người dùng chuyển ứng dụng. Trạng thái tác vụ được lưu trong WorkManager và hiển thị lại khi mở app. Đây là nền tảng xử lý nền; chưa kiểm thử trên thiết bị thật, và việc force-stop/hạn chế pin của hãng điện thoại có thể làm gián đoạn. Tải Hongguo và dịch hàng loạt chưa triển khai.

## Cập nhật trong ứng dụng

Ứng dụng kiểm tra GitHub Releases tại `longtb2-coder/Dichvideo`. Khi có Release mới kèm APK, màn hình cập nhật sẽ cho phép tải APK và mở trình cài đặt Android để cập nhật đè lên bản hiện tại. Android yêu cầu người dùng xác nhận cài đặt.

Để cập nhật đè được, các bản APK phải dùng cùng `applicationId` và cùng khóa ký. Không commit keystore/khóa bí mật vào repo. Xem `docs/RELEASE_AND_UPDATE.md`.

## Build

Mở repo bằng Android Studio hoặc dùng GitHub Actions workflow `Android CI` để build debug APK. Workflow tải APK làm artifact.

## Phiên bản

Mã phiên bản được quản lý tại `app/build.gradle.kts`. Mỗi bản phát hành tăng `versionCode`; tạo GitHub Release và đính kèm APK có tên `DICHVIDEO.apk`.

## Nhập và xử lý hàng loạt phim Hongguo

Hướng phát triển cho luồng Hongguo → chọn một/nhiều/toàn bộ tập → tải/import hợp lệ → dịch từng tập → ghép phim dài được ghi tại [`docs/HONGGUO_BATCH_WORKFLOW.md`](docs/HONGGUO_BATCH_WORKFLOW.md). Hiện app mới có chọn nhiều video cục bộ, quét OCR hàng loạt theo thứ tự và ghép clip tương thích; chưa có bộ phân tích link Hongguo hoặc tải trực tiếp từ nền tảng.\n\n## Xóa chữ Trung Quốc – chế độ review, chất lượng cao, hybrid

Phương án triển khai theo các giai đoạn (Android review + máy chủ riêng tùy chọn), quy trình mask theo nét chữ, phục hồi nền theo thời gian, hợp đồng tác vụ máy chủ và tiêu chí kiểm thử được ghi tại [`docs/HYBRID_TEXT_REMOVAL_IMPLEMENTATION.md`](docs/HYBRID_TEXT_REMOVAL_IMPLEMENTATION.md). Hiện đây là kế hoạch/tiêu chí triển khai; app chưa có bộ tạo mask, inpainting hoặc xuất video đã xóa chữ.

## Nghiên cứu tham khảo

Danh sách phần mềm, dự án mã nguồn mở và quyết định tích hợp được ghi tại [`docs/REFERENCE_RESEARCH.md`](docs/REFERENCE_RESEARCH.md). Đây là tài liệu nghiên cứu; các mô hình và thư viện chỉ được tích hợp sau khi kiểm tra giấy phép và thử nghiệm thực tế.\n\nThiết kế xóa chữ và phục hồi nền (mask theo nét chữ, temporal background exposure, inpainting, giới hạn giấy phép) được ghi tại [`docs/MASK_RESTORATION_DESIGN.md`](docs/MASK_RESTORATION_DESIGN.md).
