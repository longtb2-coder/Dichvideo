# DICHVIDEO AI

## Windows desktop (đang triển khai)

Bản desktop Windows 10/11 nằm trong thư mục [`desktop`](desktop/), dùng Electron với giao diện tiếng Việt. Hiện đã nhập/xem trước video, quét OCR tiếng Trung giản thể cục bộ, nhận dạng lời thoại Trung bằng SenseVoice (tải mô hình khoảng 240 MB ở lần đầu), xem trước LaMa trên một khung hình (tải mô hình khoảng 103 MB ở lần đầu), dịch tự động Trung→Việt cục bộ (tải mô hình khoảng 82 MB ở lần đầu), sửa kết quả, xuất SRT và MP4 có phụ đề tiếng Việt, giữ âm thanh gốc. LaMa chưa xử lý/xuất toàn video; VieNeu TTS và phối giọng Việt chưa hoàn thiện trên Windows. Xem [trạng thái port, kiểm thử, ghi chú giấy phép và cách build](docs/WINDOWS_DESKTOP.md). Installer `.exe` là bản thử nghiệm, chưa phát hành chính thức.

Ứng dụng Android chuyên chuyển thể video phim Trung Quốc sang tiếng Việt. Dự án ưu tiên xử lý miễn phí/mã nguồn mở, chạy nền và giữ nguyên video nguồn.

## Trạng thái thực tế (2026-11-29)

### Đã có trong mã nguồn
- Nhập một hoặc nhiều video từ điện thoại và lưu quyền truy cập để xử lý sau.
- Quét chữ Trung Quốc trên khung hình bằng ML Kit, theo dõi vùng chữ theo thời gian và lưu báo cáo OCR.
- Dịch chữ nhận diện được sang tiếng Việt bằng mô hình ML Kit tải về thiết bị.
- Tạo timeline phụ đề từ kết quả OCR đã dịch.
- Có bộ xuất MP4 bằng Media3 Transformer, ghi phụ đề theo mốc thời gian lên hình và giữ track âm thanh nguồn khi nguồn có tiếng.
- Sau xuất, kiểm tra file MP4 có kích thước hợp lệ, đọc được thời lượng, có track hình và giữ track tiếng nguồn. Đây là kiểm tra cấu trúc cơ bản, chưa thay thế việc xem/nghe toàn bộ video trên thiết bị.
- Có bộ tạo âm thanh mẫu bằng Android Text-to-Speech nếu thiết bị đã cài giọng tiếng Việt.
- Có luồng xử lý nền WorkManager, theo dõi tiến độ, tách/ghép clip tương thích và cập nhật qua GitHub Releases.

### Mới ở mức nền tảng/thử nghiệm
- Dữ liệu timeline lời thoại và bộ lập vị trí phụ đề đã có cấu trúc, nhưng chưa được cấp dữ liệu nhận dạng lời thoại thực tế.
- TTS hiện chỉ tạo được âm thanh mẫu độc lập; chưa tổng hợp theo từng câu thoại, chưa căn chỉnh thời gian và chưa trộn vào video.
- Bộ xuất hiện tại chỉ xuất phụ đề từ OCR chữ trên hình; không được hiểu là đã dịch lời thoại phim.

### Chưa triển khai
- Nhận dạng tiếng Trung được nói trong âm thanh (ASR) và mốc thời gian từng câu.
- Dịch lời thoại theo ngữ cảnh, quản lý tên nhân vật/xưng hô và sửa từng câu.
- Tạo giọng Việt theo từng câu, tự điều chỉnh tốc độ/độ dài, trộn với âm thanh gốc và điều chỉnh âm lượng riêng.
- Xóa chữ Trung Quốc bằng mặt nạ nét chữ và phục hồi nền. Không dùng làm mờ/che hình chữ nhật để giả lập tính năng xóa chữ.
- Xuất bản phim hoàn chỉnh kết hợp phục hồi hình, lời thoại Việt, phụ đề đồng bộ và âm thanh đã phối; chưa có kiểm thử đầu-cuối trên video phim thật.

## Luồng xử lý hiện có

1. Nhập video vào danh sách.
2. Quét chữ trên hình và lưu báo cáo.
3. Dịch nội dung OCR sang tiếng Việt.
4. Tạo timeline phụ đề OCR.
5. Xuất MP4 phụ đề OCR, giữ tiếng nguồn và kiểm tra cấu trúc file.

Lưu ý: các bước trên xử lý chữ xuất hiện trong hình, không phải lời thoại được nhân vật nói.

## Các mốc cần hoàn thiện

1. **ASR lời thoại:** tích hợp bộ nhận dạng tiếng Trung chạy ngoại tuyến, xuất transcript và mốc thời gian; kiểm tra với video thật và tối ưu bộ nhớ/tốc độ.
2. **Dịch hội thoại:** dịch theo ngữ cảnh nhiều câu, có từ điển tên riêng/xưng hô và cho phép sửa câu.
3. **TTS theo đoạn:** tạo từng câu tiếng Việt, đo thời lượng, điều chỉnh tốc độ hoặc rút gọn câu khi vượt thời gian.
4. **Phối âm và phụ đề:** trộn giọng Việt với tiếng gốc theo âm lượng riêng; phụ đề đi theo câu thoại và tránh chồng lấp.
5. **Xóa chữ/phục hồi nền:** tạo mặt nạ nét chữ theo từng khung hình, tận dụng nền lộ ra ở khung lân cận, sau đó mới dùng inpainting có giấy phép phù hợp. Phải có xem trước A/B và kiểm tra nhấp nháy, chữ sót, hư hại ngoài vùng mask.
6. **Xuất và nghiệm thu:** xuất MP4 hoàn chỉnh, xác minh hình/tiếng/thời lượng/độ phân giải, rồi xem/nghe mẫu thực tế trước khi phát hành.

## Xóa chữ Trung Quốc – ranh giới hiện tại

Thiết kế xử lý chất lượng cao được ghi tại [docs/HYBRID_TEXT_REMOVAL_IMPLEMENTATION.md](docs/HYBRID_TEXT_REMOVAL_IMPLEMENTATION.md) và [docs/MASK_RESTORATION_DESIGN.md](docs/MASK_RESTORATION_DESIGN.md). Mã nguồn hiện có dữ liệu OCR/review và một số công cụ tạo mask thủ công ở màn hình đại diện, nhưng chưa có mask video được theo dõi đầy đủ, chưa có inpainting, chưa có preview phục hồi và chưa xuất được video đã xóa chữ.

## Nhập và xử lý nhiều tập

Ứng dụng hỗ trợ nhập nhiều video cục bộ và quét OCR hàng loạt theo từng video. Chưa có bộ phân tích link/tải trực tiếp Hongguo. Hướng phát triển được ghi tại [docs/HONGGUO_BATCH_WORKFLOW.md](docs/HONGGUO_BATCH_WORKFLOW.md).

## Cập nhật trong ứng dụng

Ứng dụng kiểm tra GitHub Releases tại `longtb2-coder/Dichvideo`. Khi có Release mới kèm APK, màn hình cập nhật cho phép tải APK và mở trình cài đặt Android để cập nhật đè lên bản hiện tại. Android vẫn yêu cầu người dùng xác nhận cài đặt.

Để cập nhật đè được, các bản APK phải dùng cùng `applicationId` và cùng khóa ký. Không commit keystore/khóa bí mật vào repo. Xem [docs/RELEASE_AND_UPDATE.md](docs/RELEASE_AND_UPDATE.md).

## Build và kiểm thử

GitHub Actions workflow `Android CI` chạy `testDebugUnitTest` và `assembleDebug`. CI thành công chỉ xác nhận kiểm thử/biên dịch theo workflow; không chứng minh ASR, phục hồi nền hoặc xuất phim hoàn chỉnh đã chạy tốt trên điện thoại. Cần kiểm thử bằng video thật và xem/nghe file đầu ra trước khi công bố tính năng hoàn chỉnh.

## Phiên bản

Mã phiên bản được quản lý tại `app/build.gradle.kts`. Mỗi bản phát hành tăng `versionCode`; tạo GitHub Release và đính kèm APK có tên `DICHVIDEO.apk`.
