# DICHVIDEO — HỒ SƠ TIẾN ĐỘ DỰ ÁN

## 18. Desktop Windows — 01/12/2026
- Bắt đầu trên nhánh riêng `desktop/windows-shell`, tạo từ `main` tại commit `6a412bde1198bd96d4e881ba4656c2b1a2e6800b`.
- Thêm shell Electron cho Windows 10/11 với giao diện tối tiếng Việt, chọn video qua hộp thoại native, preview/phát/tua/toàn màn hình và timeline cơ bản.
- Thêm danh sách tác vụ với trạng thái chưa có backend và thao tác hủy/xóa tác vụ đang chờ. Chưa có worker xử lý nên không có tiến trình xử lý thật.
- Thêm hợp đồng adapter Windows với `AbortSignal` và callback tiến độ để tích hợp backend port sau này.
- OCR, dịch, LaMa, SenseVoice, VieNeu TTS, phối âm và xuất MP4 chưa được port. Mã Android trong `app/` được giữ nguyên; không tạo hoặc phát hành APK.
- Thêm workflow Windows để cài dependencies và đóng gói NSIS `.exe` thành artifact. Chưa chạy được workflow hoặc xác minh app/installer trên Windows.
- Chi tiết: [docs/WINDOWS_DESKTOP.md](docs/WINDOWS_DESKTOP.md).

Cập nhật: 29/11/2026 (giờ Việt Nam)

> Đây là hồ sơ bàn giao bắt buộc của dự án. Khi tiếp tục ở cuộc trò chuyện mới, hãy đọc file này trước khi đề xuất hoặc sửa mã. Không đánh dấu chức năng "hoàn thành" chỉ vì đã có mã nguồn hoặc CI xanh.

## 1. Thông tin dự án

- Kho mã: https://github.com/longtb2-coder/Dichvideo
- Nhánh làm việc: `main`
- Ứng dụng: DICHVIDEO
- Mã ứng dụng: `com.longkaka.dichvideo`
- Phiên bản APK phát hành gần nhất: `v1.1.11`
- APK phát hành: https://github.com/longtb2-coder/Dichvideo/releases/download/v1.1.11/DICHVIDEO.apk
- Commit mã nguồn mới nhất đã kiểm tra CI: `7e108d17a0237cca852203376b71ca666eb8d9d7`
- CI run: https://github.com/longtb2-coder/Dichvideo/actions/runs/46264387961
- Trạng thái CI của commit trên: **success**. Hai job native ARM64 và verify đều thành công; job verify đã chạy kiểm thử, kiểm tra biên dịch APK/JNI và lưu APK kiểm thử.
- Lưu ý: CI thành công không chứng minh chất lượng xử lý video thực tế. APK phát hành gần nhất vẫn là v1.1.11 từ commit `d3c9e93`; chưa xác nhận có release APK mới cho commit `7e108d1`.

## 2. Quy tắc đánh giá trạng thái

- **Đã có mã**: đã tìm thấy phần triển khai trong mã nguồn, chưa mặc định chạy ổn.
- **CI đạt**: quy trình tự động biên dịch/kiểm thử đã thành công.
- **Đã nghiệm thu thực tế**: đã chạy video đầu vào, xuất video đầu ra và kiểm tra hình, tiếng, thời lượng, đồng bộ trên kết quả thật.
- Chỉ trạng thái cuối cùng mới được coi là hoàn thành yêu cầu sản phẩm.

## 3. Những phần đã có mã nguồn

- Nhập video từ điện thoại; có hỗ trợ danh sách/nhiều video ở tầng ứng dụng.
- OCR bằng ML Kit, lấy vùng chữ và glyph boxes; có báo cáo/timeline OCR.
- Theo dõi vùng chữ theo các mốc lấy mẫu.
- Giải mã âm thanh video về mono 16 kHz.
- Nhận dạng lời thoại bằng SenseVoice; chia câu kèm mốc thời gian.
- Dịch Trung–Việt trên thiết bị bằng ML Kit, dịch từng câu.
- Có tích hợp mã VieNeu Turbo, native JNI/ARM64, kho mô hình và tạo WAV theo câu.
- Có timeline lời thoại, lập cue phụ đề và các chế độ vị trí phụ đề.
- Có phối âm tiếng gốc, giọng Việt và nhạc.
- Có bộ xuất MP4 Media3, có kiểm tra sự tồn tại, dung lượng, thời lượng và track hình/tiếng.
- Có mã LaMa ONNX, tạo mask theo glyph và hiệu ứng phục hồi trong luồng xuất.
- Có WorkManager/background job và báo tiến độ.
- Có cơ chế kiểm tra bản mới và tải APK cập nhật trong ứng dụng.

## 4. Những phần đã sửa gần đây

Commit `7e108d17a0237cca852203376b71ca666eb8d9d7` — “Áp dụng lựa chọn duyệt vùng chữ khi xuất video”:

- Khi có dữ liệu duyệt vùng chữ `latest_text_review` khớp video nguồn, luồng xuất đọc danh sách track và chỉ xử lý track có `approved=true`.
- Nếu không có bản duyệt hợp lệ thì giữ luồng OCR tự động.
- CI run `46264387961` đã thành công ở cả hai job native ARM64 và verify.

Giới hạn: thay đổi này nối lựa chọn duyệt/từ chối track OCR vào xuất video; không có nghĩa nét cọ thủ công đã trở thành mask phục hồi pixel đầy đủ.

## 5. Các việc còn thiếu / chưa được nghiệm thu

### Ưu tiên 1 — Xóa chữ và phục hồi hình ảnh
- Mặt nạ cọ tô/tẩy trong màn hình duyệt hiện chưa được nối thành mask pixel thực tế cho bộ phục hồi; cần nối đúng dữ liệu nét cọ, tọa độ, kích thước và khung hình.
- OCR quét mẫu tối đa 450 khung hình, khoảng lấy mẫu tối thiểu 300 ms; chưa quét mọi khung hình. Chữ xuất hiện ngắn có thể bị bỏ sót.
- Timeline vùng chữ nội suy/giữ vị trí gần nhất; chưa bảo đảm tracking chính xác khi chữ hoặc cảnh chuyển động.
- LaMa đã có trong luồng xuất ở mức mã, nhưng chưa có bằng chứng video thật cho thấy xóa sạch, phục hồi nền tự nhiên, không bóng chữ, không nhòe và không nhấp nháy.
- Cơ chế nhất quán thời gian hiện dùng so sánh/block matching; không được quảng bá là optical flow toàn khung hoặc bảo đảm chống nhấp nháy hoàn hảo.

### Ưu tiên 2 — Dịch và phụ đề
- Dịch từng câu chưa có bằng chứng quản lý ngữ cảnh xuyên đoạn, tên nhân vật và cách xưng hô nhất quán.
- ASR segment hiện không gán `sourceBox`; vì vậy chế độ phụ đề theo vị trí chữ gốc có thể fallback xuống dưới màn hình.
- Chưa có bằng chứng diarization/phân biệt người nói thật; các enum chế độ giọng không chứng minh được nhận dạng từng nhân vật.
- Chưa nghiệm thu đồng bộ thời gian giữa câu dịch, WAV và phụ đề trên video thực.

### Ưu tiên 3 — Xuất video và xử lý nhiều tập
- Bộ xuất có kiểm tra metadata/tồn tại/track nhưng chưa kiểm tra decode toàn bộ video đầu ra và chất lượng hình ảnh/âm thanh bằng phát lại thực tế.
- Nhập nhiều video và một số bước batch đã có mã; chưa nghiệm thu pipeline nhiều tập từ OCR/ASR đến dịch, TTS và xuất.
- Chưa xác nhận hiệu năng, RAM, nhiệt độ, thời gian xử lý và độ ổn định trên điện thoại mục tiêu.

## 6. Kiểm thử thực tế

- Hiện chưa có video MP4 mẫu Trung Quốc sẵn có trong tệp đính kèm/thư viện của phiên làm việc trước.
- Vì vậy chưa có video đầu vào và đầu ra được đối chiếu; không được ghi rằng xóa chữ, dịch, TTS hoặc xuất video đã nghiệm thu.
- Khi có video mẫu ngắn, cần chạy toàn bộ quy trình và lưu kết quả/nhận xét: hình trước-sau, chữ bị sót, bóng/nhòe, nhấp nháy, câu dịch, giọng đọc, đồng bộ phụ đề, âm thanh, thời lượng và khả năng phát MP4.

## 7. Thứ tự công việc tiếp theo

1. Rà soát chính xác cấu trúc dữ liệu review/mask và nối nét cọ tô/tẩy vào mask pixel được LaMa sử dụng; không làm thay đổi chức năng không liên quan.
2. Bổ sung kiểm thử tự động cho lọc track approved/rejected và ánh xạ tọa độ mask.
3. Cải thiện việc theo dõi vùng chữ giữa các khung hình; đánh giá phương án quét thích ứng theo chuyển động thay vì chỉ tăng số mẫu một cách mù quáng.
4. Nối tọa độ vùng chữ phù hợp vào phụ đề và xử lý riêng phụ đề lời thoại so với chữ OCR trên màn hình.
5. Rà soát dịch theo ngữ cảnh và phân biệt người nói; chỉ tuyên bố hoàn thành khi có kết quả kiểm thử.
6. Chạy video mẫu xuyên suốt, kiểm tra MP4 đầu ra thật.
7. Chỉ phát hành APK mới sau khi CI, chữ ký tương thích với bản đang cài và kiểm tra cài đè đều đạt. Không yêu cầu người dùng gỡ ứng dụng.

## 8. Quy tắc bàn giao giữa các cuộc trò chuyện

Khi người dùng mở cuộc trò chuyện mới và nói tiếp tục DICHVIDEO:
1. Đọc file `STATUS.md` này và kiểm tra commit/CI/release hiện tại trên GitHub vì trạng thái có thể đã thay đổi.
2. Báo ngắn gọn: APK mới nhất, commit mới nhất, CI, phần đã nghiệm thu, phần chưa nghiệm thu và đúng việc tiếp theo.
3. Tiếp tục từ mục 7, không hỏi người dùng kể lại yêu cầu cũ.
4. Sau mỗi thay đổi đáng kể, cập nhật file này bằng commit mới; ghi rõ commit, CI, lỗi còn lại và bằng chứng kiểm thử.
5. Không lặp lại các báo cáo tiến độ nhỏ không có sản phẩm; không nói đang chạy nền khi chưa có hành động thực tế.


## 9. Thay đổi mã nguồn mới ngày 29/11/2026 — đang chờ CI

Đã có commit mới trên `main`:
- `2b4b7b5`: thêm `ReviewedTextTrackApplier.kt`.
- `00fcf7c`: thêm kiểm thử `ReviewedTextTrackApplierTest.kt`.
- `7521ce7`: sửa `MediaJobWorker.kt` để dùng bộ áp dụng duyệt mới khi xuất.

Mục tiêu sửa lỗi cụ thể:
- Trước thay đổi: luồng xuất chỉ lọc track theo `approved=true`, bỏ qua thời gian bắt đầu/kết thúc và các khung tọa độ `temporalBoxTrack` mà người dùng đã chỉnh trong màn hình duyệt.
- Sau thay đổi: track bị từ chối bị loại; track được duyệt sẽ dùng khoảng thời gian và các khung tọa độ chuẩn hóa đã lưu làm cửa sổ OCR cho từng mốc xử lý.
- Có ba kiểm thử mới: loại track bị từ chối; áp dụng thời gian/toạ độ keyframe; từ chối tọa độ không hợp lệ.

Giới hạn còn lại:
- Nét cọ `maskStrokes` vẫn chưa được chuyển thành mặt nạ pixel đưa vào LaMa. Thay đổi này mới nối lựa chọn duyệt, thời gian và khung vùng; không được tuyên bố đã hoàn thành xóa theo nét cọ.
- Kết quả CI và kiểm thử của commit mới cần được kiểm tra trước khi xác nhận phần sửa này hoạt động.


## 10. Cập nhật tiếp theo — 29/11/2026, 22:45 giờ Việt Nam

### Mốc mã nguồn hiện tại
- Commit mới nhất trên `main`: `56800193dd23740c8ee473b32a3e70d81e38514d`.
- Commit bổ sung bộ điều phối tự động: `183c1a2eafa917c5d74a9525ffbb408b0bbf8cc3`.
- Commit bổ sung nút bắt đầu một lần: `56800193dd23740c8ee473b32a3e70d81e38514d`.
- [Mã nguồn mới nhất](https://github.com/longtb2-coder/Dichvideo/commit/56800193dd23740c8ee473b32a3e70d81e38514d).
- [CI của mã nguồn mới nhất](https://github.com/longtb2-coder/Dichvideo/actions/runs/46280388366).

### Thay đổi vừa thực hiện
- Thêm hành động `one_tap_full_video` vào MediaJobWorker.
- Luồng một lần bấm hiện gọi tuần tự: nhận dạng và dịch lời thoại → tạo WAV theo câu bằng VieNeu → xuất MP4 với xử lý xóa chữ Trung qua OCR/LaMa và phụ đề/âm thanh.
- Thêm nút “BẮT ĐẦU TỰ ĐỘNG — XỬ LÝ TRỌN VIDEO” vào màn hình Dịch video.
- Các công cụ từng bước cũ vẫn còn để dùng riêng khi cần; người dùng không cần chạy chúng nếu dùng nút tự động.

### Trạng thái kiểm tra — chưa được xác nhận
- CI run `46280388366` của commit mới nhất đang ở trạng thái `pending/queued`; job native ARM64 chưa bắt đầu. Không được nói đã biên dịch thành công.
- CI run trước đó `46280154051` vẫn đang `in_progress` ở bước biên dịch SEA-G2P; chưa có kết quả cuối.
- Chưa có APK mới; APK phát hành gần nhất vẫn là `v1.1.11`.
- Chưa chạy video mẫu thực tế; chưa xác minh chất lượng xóa chữ, đồng bộ lời thoại, giọng đọc và MP4 trên video thật.

### Giới hạn cần giải quyết tiếp
- Quy trình một lần bấm mới bao gồm nhận dạng/dịch lời thoại và tạo giọng đọc; phần dịch chữ Trung xuất hiện trên hình chưa được hợp nhất thành nội dung dịch trong cùng timeline. Hiện OCR/LaMa được gọi ở giai đoạn xuất để xóa chữ, nhưng chưa chứng minh dịch mọi chữ trên hình.
- Cần chờ CI của commit mới; sửa ngay nếu Kotlin/Gradle báo lỗi.
- Sau khi CI đạt, cần kiểm tra workflow phát hành, chữ ký APK và khả năng cài đè trước khi gửi bản cập nhật.
- Chỉ nghiệm thu sau khi chạy video MP4 thực tế. Chưa có video mẫu từ người dùng trong phiên hiện tại.

### Việc tiếp theo bắt buộc
1. Theo dõi CI `46280388366` đến khi kết thúc; lấy log lỗi nếu thất bại và sửa trực tiếp.
2. Kiểm tra APK build, chữ ký trùng bản phát hành và phát hành APK thử nếu đủ điều kiện.
3. Hoàn thiện việc hợp nhất dịch chữ trên hình vào pipeline tự động, không yêu cầu người dùng chạy từng công cụ.
4. Chạy video mẫu thực tế và đánh giá đầu ra trước khi tuyên bố hoàn thành.

## 11. Cập nhật 30/11/2026 — chống tải VieNeu trùng lặp

### Mã nguồn đã cập nhật
- 799db1d4bf9e90bb19f0c1e99d7f0df07d9ecc66: nút tải giọng kiểm tra gói VieNeu/giọng đã có trên máy; nếu đủ tệp theo kích thước đã xác minh thì không tạo lượt tải mới. Tác vụ cài đặt + tạo giọng mẫu dùng WorkManager unique work với chính sách KEEP, nhấn lặp khi tác vụ đang chạy không xếp thêm tác vụ tải trùng.
- 4f9b0c433ee12011a05d2aa9926cd2efd4dc7cfe: thêm VieNeuModelStore.isInstalled() để kiểm tra nhanh model, từ điển và hai tệp dữ liệu giọng đã chọn.
- CI Android mới: https://github.com/longtb2-coder/Dichvideo/actions/runs/46399838170, đang chờ bắt đầu tại thời điểm cập nhật hồ sơ.
- Thay đổi này mới được ghi vào main; chưa có APK mới và chưa kiểm tra trên điện thoại.

### Phạm vi và giới hạn
- Model + từ điển vẫn được kiểm tra SHA-256 khi tải lần đầu; các tệp tải hợp lệ được giữ trong bộ nhớ riêng của ứng dụng để dùng lại.
- Đổi sang giọng chưa tải sẽ tải dữ liệu giọng đó; không tải lại model/từ điển nếu đã đủ.
- Kiểm tra isInstalled() dùng kích thước tệp để tránh đọc/hash hàng trăm MB ngay trên luồng giao diện. Việc xác minh nội dung vẫn nằm trong luồng tải/cài đặt.
- Cần đợi CI xác nhận biên dịch và kiểm thử; sau đó kiểm tra lại trạng thái tác vụ trùng và khả năng dùng lại gói đã tải trên máy thật.


## 12. Trạng thái chạy nền và khóa tải VieNeu (30/11/2026)
- Sửa màn hình khi mở lại ứng dụng: luôn hiển thị tác vụ đang chạy/đang chờ hoặc kết quả hoàn tất/thất bại mới nhất thay vì chỉ hiện khi còn tác vụ active.
- Thêm thông báo Android riêng khi tác vụ nền hoàn thành hoặc thất bại; thông báo tiến độ vẫn giữ trạng thái đang chạy.
- Khóa cài đặt VieNeu dùng chung giữa các worker: tác vụ tạo giọng mẫu và tác vụ dịch video không thể cùng lúc tải/ghi đè một bộ model, từ điển hoặc voice asset. Khóa được bảo vệ trong cùng tiến trình và bằng file lock trên thiết bị.
- Mục tiêu: tài nguyên đã tải đủ được kiểm tra và tái sử dụng; không tải lặp do hai luồng nền chạy đồng thời.
- Chưa coi là nghiệm thu cho tới khi Android CI thành công và có kiểm tra thực tế việc tải một lần, chạy lại không tải lại, thông báo hoàn thành/thất bại.

## 13. Cập nhật kiểm tra kỹ thuật ngày 01/12/2026

### Mốc mã nguồn và bản APK
- Commit mới nhất đã kiểm tra: `47467cf9e31ac2a98bb8eff9cb4d9ea8e642f429`.
- CI Android: [run 46450762772](https://github.com/longtb2-coder/Dichvideo/actions/runs/46450762772) — **success**.
- Workflow phát hành: [run 46450762810](https://github.com/longtb2-coder/Dichvideo/actions/runs/46450762810) — **success**.
- Release hiện tại: [DICHVIDEO AI v1.1.13](https://github.com/longtb2-coder/Dichvideo/releases/tag/v1.1.13), target đúng commit `47467cf9`.
- APK: [DICHVIDEO.apk](https://github.com/longtb2-coder/Dichvideo/releases/download/v1.1.13/DICHVIDEO.apk), dung lượng 81,188,277 byte.
- Workflow phát hành đã chạy bước xác minh chữ ký trùng với bản phát hành đang có và báo thành công.
- Các kết quả trên xác nhận CI và đóng gói APK; **không xác nhận xử lý video thật trên điện thoại**.

### Rà soát luồng xuất và xóa chữ
- `DialogueVideoCompositionExporter` tạo file `DICHVIDEO_full_<timestamp>.mp4` trong `context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)`; nếu không có vùng external app-specific thì fallback về `context.filesDir/Movies`. Đây là vùng Movies riêng của ứng dụng, không phải thư mục Movies công khai.
- Bộ xuất hiện kiểm tra file, thời lượng, track hình/tiếng, giải mã khung hình đầu/giữa/cuối và gói âm thanh đầu tiên. Đây là kiểm tra cấu trúc cơ bản, chưa thay thế việc phát lại và xem chất lượng toàn bộ video.
- `LaMaVideoTextRemovalEffect` đưa từng frame qua worker CPU riêng; `TemporalTextRemovalFrameSession` dựng mask và gọi LaMa cho mỗi frame có chữ, sau đó giữ lịch sử một frame để ổn định tạm thời.
- Với video 127 giây/30 FPS, số frame đầu ra lý thuyết khoảng 3.819. Nếu vùng chữ hoạt động trong phần lớn thời lượng, số lượt suy luận LaMa có thể lên tới hàng nghìn. Chưa có benchmark trên điện thoại mục tiêu; đây là rủi ro hiệu năng ưu tiên cao.
- Mỗi frame hiện còn tạo mảng pixel toàn khung, dựng mask, quét mask để tìm crop, tạo tensor và thực hiện suy luận ONNX. Cần đo và tối ưu allocations/scan/crop trước khi kết luận tốc độ đáp ứng.
- OCR đang lấy mẫu với bước `max(300ms, duration/450)`; vùng chữ xuất hiện ngắn hoặc thay đổi nhanh có thể bị bỏ sót.
- Temporal consistency hiện là block matching giới hạn ±8 pixel, không phải optical flow đầy đủ. Không được tuyên bố đã giải quyết mọi chuyển động hoặc nhấp nháy.

### Đánh giá thực tế hiện tại
- Đã kiểm tra mã nguồn, metadata và một số khung hình của video mẫu `16607.mp4` trong thư viện.
- Môi trường làm việc không có Android emulator/thiết bị ARM64 được nối để cài APK và chạy pipeline. Vì vậy chưa tạo được video đầu ra từ ứng dụng trong phiên kiểm tra này.
- Chưa thể đánh giá đạt/chưa đạt về độ sạch chữ, bóng chữ, phục hồi nền, nhấp nháy, thời gian xử lý, nhiệt độ, đồng bộ phụ đề/giọng và phát lại MP4.
- Trạng thái sản phẩm: **đã có mã + CI/release đạt; chưa nghiệm thu video thực tế; chưa hoàn thành**.

### Kế hoạch kỹ thuật tiếp theo
1. Tạo benchmark/instrumentation cho bộ LaMa theo độ phân giải, diện tích mask, số frame và thời gian/frame; ghi peak memory và lỗi OOM.
2. Tối ưu đường xử lý pixel/mask: giới hạn xử lý vào vùng ROI, tránh quét và cấp phát toàn khung nhiều lần nếu có thể mà vẫn bảo toàn pixel ngoài mask.
3. Đánh giá chiến lược xử lý theo track và chuyển động; không tái sử dụng ảnh đã phục hồi qua nhiều frame nếu có thể làm sai nền động.
4. Bổ sung test trên video mẫu ngắn và dài; kiểm tra đầu, giữa, cuối cùng các điểm chuyển cảnh và vị trí chữ di chuyển.
5. Sau khi có runtime Android thật, xuất MP4, phát lại và đánh giá chất lượng trước khi nâng mức trạng thái.
6. Chỉ phát hành APK tiếp theo khi có sửa đổi có ích và CI đạt; không tạo APK chỉ để thay đổi số phiên bản.

## 14. Tối ưu mặt nạ nét chữ — 01/12/2026
- Commit mã xử lý: `f31c4d3a400b74c4eb7278f8265270d3f0d643ef`.
- Commit kiểm thử bổ sung: `2db9b902643a1872171400eb044459efdf383554`.
- `GlyphPixelMaskBuilder` trước đây quét toàn bộ ảnh để giãn mặt nạ 1 pixel, dù chữ chỉ chiếm một vùng nhỏ. Nay giãn mặt nạ trong phạm vi các cửa sổ OCR và đếm pixel ngay khi thêm điểm ảnh; giữ nguyên quy tắc không tô kín cả khung OCR.
- Bổ sung kiểm tra đơn vị cho viền giãn 1 pixel và xác nhận vùng lân cận ngoài nét chữ vẫn không bị chọn.
- CI và workflow phát hành cho commit `2db9b902` đang chạy tại thời điểm cập nhật. Chưa tuyên bố đạt cho tới khi workflow kết thúc.
- Đây là tối ưu tính toán mask, không phải bằng chứng chất lượng inpainting đã đạt. Cần benchmark trên Android và kiểm tra video MP4 thực tế trước khi kết luận.

## 15. Lưu và mở video MP4 sau khi xuất — 01/12/2026
- Commit giao diện/kết quả: `b7be3818d41a09022f483ed3209946498093710b`.
- Khi tác vụ `ACTION_EXPORT_FULL_DIALOGUE` hoàn tất, app lưu `latest_exported_video_path` vào SharedPreferences.
- Màn hình chính và màn hình dịch video khôi phục nút **MỞ VIDEO MP4 ĐÃ XUẤT** nếu tệp còn tồn tại; đường dẫn lưu đầy đủ được hiển thị.
- Thêm AndroidX FileProvider và cấu hình đường dẫn cho cả thư mục Movies external app-specific lẫn fallback nội bộ để mở video an toàn bằng ứng dụng phát video.
- Đã tăng `versionCode` lên 16 và `versionName` lên 1.1.14 để bản cập nhật có thể nâng cấp trên bản 1.1.13.
- CI và workflow phát hành trên commit mới nhất cần hoàn tất trước khi cung cấp APK. Việc thêm nút mở MP4 chưa được kiểm tra trên thiết bị Android thực tế.


## 16. Tối ưu đường xử lý pixel LaMa — 01/12/2026
- Commit: `3cca2bd3d30af4d5980336654e409ca698cde819`.
- `LaMaInpaintingEngine` trước đây gọi `Bitmap.getPixel()` và `Bitmap.setPixel()` lặp từng pixel trong vùng crop. Nay đọc toàn khung bằng `getPixels()`, lấy crop từ mảng RAM và ghi lại crop bằng một lần `setPixels()`. Mặt nạ và nguyên tắc chỉ thay đổi pixel được chọn vẫn được giữ.
- Mục tiêu là giảm chi phí JNI và thời gian xử lý trên mỗi frame; chưa có benchmark nên không ghi nhận mức tăng tốc cụ thể, cũng chưa khẳng định chất lượng/hình ảnh đầu ra.
- Android CI run `46553929768` đang queued tại thời điểm cập nhật; cần chờ kết quả.
- **Lưu ý bản phát hành:** tag `v1.1.14` hiện tồn tại nhưng API GitHub cho biết tag đang trỏ tới commit `789afdf327003209e384a1145f80eac8ae2bc5db`, không phải HEAD `729b3288...` hoặc commit tối ưu mới. Không được coi APK v1.1.14 hiện có là bản chứa đầy đủ các thay đổi mới nhất. Cần kiểm tra lại workflow phát hành và target commit trước khi gửi APK.
- Chưa có thiết bị Android/emulator để chạy video mẫu xuyên pipeline; chất lượng xóa chữ, độ mượt, nhiệt độ, RAM và thời gian xuất vẫn chưa nghiệm thu.


## 17. Điều tra lỗi bản 1.1.14 và sửa khả năng dừng tác vụ — 01/12/2026
- Xác minh release GitHub `v1.1.14`: tag trỏ tới commit `3cca2bd3d30af4d5980336654e409ca698cde819`; workflow phát hành run `46553930023` thành công, gồm biên dịch APK ký số và kiểm tra chữ ký. Điều này chỉ xác nhận APK được biên dịch/phát hành, không xác nhận chạy ổn trên điện thoại.
- Android CI run `46553965879` trên commit `a7fd50c728bbcab95717d611b9f7d1d3340c4c25` thành công: `testDebugUnitTest` và `assembleDebug` đều BUILD SUCCESSFUL. Các bài test này là unit test JVM, không chạy ứng dụng trên Android thật.
- Đối chiếu luồng VieNeu: nút tải mẫu đưa Worker vào foreground, nhưng giao diện trước đây không cung cấp thao tác hủy trực tiếp. Phần chờ khóa cài đặt dùng `FileChannel.lock()` đồng bộ, không kiểm tra cờ hủy trong lúc chờ. Đây là điểm có thể làm người dùng thấy tác vụ tải/chạy nền không dừng được.
- Đã sửa trong commit `789696afbad43171a28e0330f90bf5d3041a6472` và `25d68c1e9d1e115f73869f94f8df5687635caaca`: chờ khóa theo vòng lặp `tryLock()` có kiểm tra hủy; tránh chặn vô hạn khi worker khác đang giữ khóa.
- Đã sửa giao diện trong commit `7b062fba35507e00aa76fd8a6512404036c7b335`: thêm nút xác nhận dừng tất cả tác vụ có tag xử lý media, gồm tác vụ tải giọng và các tác vụ đang xếp hàng. Tệp tài nguyên đã tải xong được giữ lại.
- Đã sửa câu trạng thái ở commit `0ce71385c20ecb8ac7375d41940fbce96567bb43`: thông báo chỉ kiểm tra và tải phần còn thiếu, không ám chỉ luôn tải lại toàn bộ.
- Đã tăng phiên bản trong commit `6cb47ff0a6f7542bf2822b89f0eae0fccf785e72`: versionCode 17, versionName 1.1.15. CI/release chạy theo các commit sau; phải xác minh tag cuối cùng trỏ đúng commit mới nhất trước khi gửi APK.
- Môi trường hiện tại không có Android SDK, adb hoặc emulator; chưa thể cài APK và tái hiện thao tác trên điện thoại. Không tuyên bố đã kiểm thử runtime Android hoặc video MP4 thật.
- Việc còn phải xác nhận: CI/release của `1.1.15` phải thành công; kiểm tra log test; sau đó cần Android thật để xác nhận nút dừng hoạt động, tải tài nguyên xong không tải lại, app thoát/mở lại bình thường và pipeline xuất video.


## 17. Sửa lỗi ghi nhận MP4 sau tác vụ — 01/12/2026
- Commit: `91bb69419f24dfcdbbc8fe4714881f647d25be97`.
- Xác định lỗi trong `MainActivity.renderBackgroundJobInfo()`: chỉ lưu và hiện nút mở MP4 khi action là `ACTION_EXPORT_FULL_DIALOGUE`; quy trình tự động một chạm (`ACTION_ONE_TAP`) và xuất phụ đề (`ACTION_EXPORT_SUBTITLES`) có trả `output_path` nhưng UI không lưu/không hiện nút mở. Đồng thời thông báo thành công của xuất MP4 bị dòng trạng thái chung ghi đè.
- Đã sửa: nhận diện đủ ba loại tác vụ xuất video, chỉ lưu đường dẫn khi tệp thực sự tồn tại, hiện nút mở MP4 và giữ thông báo thành công thay vì ghi đè.
- Phiên bản mã nguồn hiện trên nhánh main là `versionCode 17 / versionName 1.1.15` (đã được nâng từ trước commit này); không tăng thêm phiên bản trong commit sửa UI.
- CI và phát hành cho commit này đang chạy; chưa có APK xác nhận chứa sửa đổi.
- Đã kiểm tra tệp mẫu đầu vào `16607.mp4` bằng FFprobe/FFmpeg trong môi trường: 127.313 giây, 1080x1920, 30 FPS, H.264/AAC; giải mã toàn bộ tệp nguồn không báo lỗi. Đây chỉ là kiểm tra video nguồn, chưa phải chạy pipeline Android.
- Môi trường hiện tại không có Android SDK, adb hoặc thiết bị giả lập; không thể cài APK và chạy quy trình xuất MP4 thật tại đây. Không ghi nhận nghiệm thu chất lượng xóa chữ, đồng bộ âm thanh hay độ mượt trên điện thoại.
