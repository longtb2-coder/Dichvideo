# Giọng đọc và phụ đề thông minh

## Phần đã đưa vào mã nguồn

- Màn hình **Giọng đọc & phụ đề** trong mô-đun Dịch video.
- Lưu cài đặt bằng SharedPreferences, giữ lựa chọn sau khi đóng/mở ứng dụng.
- Chế độ giọng đọc: một giọng xuyên suốt (mặc định), phân giọng nam/nữ theo vai, hoặc gán giọng riêng theo nhân vật.
- Chế độ phụ đề: thông minh kết hợp (mặc định), tất cả ở dưới, hoặc ưu tiên vị trí chữ gốc.
- Mức âm lượng được lưu riêng: âm thanh gốc, giọng Việt, nhạc nền.
- Mô hình TimedDialogueSegment lưu lời Trung, lời Việt, thời gian bắt đầu/kết thúc, nhân vật, loại nội dung và hộp chữ chuẩn hóa.
- DialogueTimelineCodec đọc/ghi dữ liệu theo schema 1.
- DialogueTimelinePlanner tạo kế hoạch vị trí phụ đề và quyết định điều chỉnh giọng dựa trên thời lượng TTS đã đo:
  - Không cần tăng tốc nếu audio nằm trong khoảng thoại.
  - Chỉ đề xuất điều chỉnh nhẹ tối đa 1.15x.
  - Nếu vượt quá, yêu cầu rút gọn bản dịch thay vì ép giọng quá nhanh.

## Luồng xử lý mục tiêu

1. Nhận dạng lời thoại tiếng Trung và dấu thời gian từng câu.
2. Phân biệt lời thoại với chữ trong cảnh (biển hiệu, tin nhắn, bảng thông báo).
3. Dịch theo ngữ cảnh, lưu thuật ngữ/tên nhân vật thống nhất.
4. Tạo giọng Việt theo cấu hình và gán giọng ổn định cho người nói.
5. Đo thời lượng audio TTS thực tế; điều chỉnh nhẹ hoặc yêu cầu rút gọn câu.
6. Tạo phụ đề từ cùng dữ liệu thời gian, tránh tạo hai lớp phụ đề trùng nhau.
7. Ghép audio, phụ đề và video đã phục hồi nền; xác minh MP4.

## Chưa hoàn thành / chưa được xác minh

- Chưa có bộ nhận dạng lời thoại tiếng Trung có dấu thời gian cấp câu.
- Chưa tích hợp TTS tạo file giọng Việt cho từng câu.
- Chưa có bộ ghép âm thanh gốc/giọng Việt/nhạc nền.
- Chưa có renderer phụ đề hoặc MP4 xuất ra từ timeline này.
- Chưa chạy kiểm thử Android trên thiết bị/video mẫu; CI cần xác nhận sau commit.

Các lựa chọn trên hiện là cấu hình được lưu và nền tảng dữ liệu/lập kế hoạch. Không hiển thị trạng thái “đã dịch phim” hoặc “đã xuất video” trước khi các công đoạn thực tế được nối và kiểm tra.
