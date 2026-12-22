# VietSub (bản thử 0.2) - cần Android 13 trở lên

## Tạo file APK
Cách 1 (GitHub, không cần cài gì): giải nén, tạo repo mới, đưa TẤT CẢ file lên (kể cả thư mục ẩn .github;
nên dùng GitHub Desktop). Mở tab Actions, đợi chạy xong, tải "VietSub-apk".
Cách 2: mở thư mục bằng Android Studio, Build > Build APK(s).

## Dùng
1. Cài APK, mở VietSub, chọn tiếng Anh/Nhật và lồng tiếng nếu muốn.
2. Bấm Bắt đầu, cấp quyền, cho phép hiển thị trên ứng dụng khác, rồi bấm Bắt đầu lần nữa.
3. Chọn chia sẻ "Toàn bộ màn hình", rồi mở video. Dừng: chạm thông báo VietSub.

## Kiểm thử trên máy
Thử lần lượt Chrome, YouTube, TikTok, Facebook với tiếng Anh, rồi tiếng Nhật.
Ghi lại: tên máy, phiên bản Android, dòng chữ báo lỗi, độ trễ.

## Dịch thẳng Nhật → Việt
Đăng ký gói DeepL API Free, sao chép khóa, dán vào ô trong app, chọn "Video tiếng Nhật".
Cần mạng; văn bản nhận dạng được sẽ gửi tới DeepL. Để trống ô khóa thì dùng ML Kit như cũ.
