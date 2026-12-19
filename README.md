# Thì Thầm

Ứng dụng JavaFX để hai người nhắn tin và gọi thoại trực tiếp trên mạng nội bộ. Không cần máy chủ riêng hoặc cơ sở dữ liệu.

## Chạy thử nhanh trên Windows

Cần JDK 21 có keytool và Maven 3.9 trên PATH. Lần đầu cần mạng để Maven tải JavaFX 21.0.10. Trên máy đã thiết lập sẵn có thể mở **Demo.cmd** để chạy hai cửa sổ. Giữ cửa sổ lệnh mở trong lúc dùng.

1. Cửa sổ A nhập tên An, giữ địa chỉ 127.0.0.1 và bấm **Tạo phòng riêng**.
2. Khi hiện **Đang chờ người tham gia**, chọn **Sao chép mã mời**.
3. Cửa sổ B nhập tên Bình, dán mã vào **Mã mời** và chọn **Tham gia phòng**.
4. Nhập tin ở một bên và nhấn Enter. Thử **Gọi thoại** và **Từ chối**. Khi rời phòng, tạo mã mới cho lần tiếp theo.

## Tìm người đang chờ

Ở máy tạo phòng, chọn IP LAN của card mạng đang dùng, đánh dấu **Cho phép tìm thấy trên LAN** rồi tạo phòng. Tùy chọn này mặc định tắt và được đặt lại khi rời phòng. Trên máy kia, chọn IP LAN của chính máy đó và bấm **Tìm người trong LAN**. Chọn người rồi dán mã mời đã nhận riêng. Dùng **Bỏ chọn** để quay lại nhập trực tiếp. Mỗi lần tìm lấy danh sách mới trong khoảng 1,2 giây.

Nếu thử hai cửa sổ trên cùng máy, giữ 127.0.0.1 ở cả hai bên. Khi đó truy vấn chỉ chạy trên máy này. Khi dùng địa chỉ LAN, truy vấn UDP broadcast đến cổng 45831 của mạng con. Chỉ người đã đồng ý và đang chờ mới trả về tên, IP và cổng TCP. Không gửi mã mời hay khóa trong gói tìm kiếm. Kết quả tìm không chứng minh danh tính. Nếu mạng chặn broadcast hoặc cổng đang bận, dùng mã mời trực tiếp.

## Thử giọng nói trên hai máy

Chép thư mục dự án sang máy Windows thứ hai đã cài JDK 21 và Maven. Dùng **Chay.cmd** trên từng máy. Máy tạo chọn IP mạng LAN của mình, ví dụ 192.168.1.10. Địa chỉ 127.0.0.1 chỉ dùng trong cùng một máy. Mạng phải cho phép hai máy kết nối trực tiếp. Hai bên dùng tai nghe và cần mic, loa mặc định hỗ trợ PCM mono 16 kHz, 16 bit. Hai cửa sổ cùng dùng một mic và loa trên một máy có thể gây vọng âm hoặc tranh chấp thiết bị.

Chọn **Gọi thoại** rồi chọn **Nghe máy** ở đầu kia. Thử tắt mic, bật mic và kết thúc. Nếu không mở được thiết bị, kiểm tra thiết bị mặc định và quyền truy cập mic. Cuộc gọi chờ tối đa khoảng 30 giây.

## IntelliJ IDEA và Scene Builder

- Mở thư mục chứa pom.xml, chọn Project SDK 21 và nạp dự án Maven. Chạy nút Run bên cạnh main trong src/main/java/vn/thitham/Main.java. Nếu IntelliJ đề nghị loại trừ thư mục khỏi Microsoft Defender, không cần chọn tùy chọn này.
- Chạy bằng Maven với `mvn javafx:run`. Kiểm thử bằng `mvn test`.
- Nhấp **Mo-SceneBuilder.cmd** trên máy này để mở src/main/resources/chat.fxml bằng Scene Builder. Nếu chuyển máy, dùng File → Open trong Scene Builder. Giữ các fx:id và tên hàm onAction khi chỉnh bố cục. Màu sắc nằm trong theme.css.
- Controller.java quản lý giao diện và trạng thái gọi. Room.java xử lý kết nối và khung dữ liệu. Identity.java tạo và kiểm tra chứng chỉ. Voice.java thu phát âm thanh. VoiceUdp.java xử lý thoại UDP mã hóa. Discovery.java tìm người đang chờ trên mạng nội bộ.
- RoomTest.java kiểm tra mã sai, giới hạn hai người, văn bản tiếng Việt, tín hiệu cuộc gọi và 50 khối PCM tổng hợp mỗi chiều qua UDP, lọc gói sai và tìm người trên địa chỉ vòng lặp. Các phép thử này không kiểm tra chất lượng mic và loa.

## Giới hạn bảo mật

Hai bên cần dùng cùng phiên bản. Tin nhắn và tín hiệu gọi đi qua TCP với TLS 1.3. Mỗi lần gọi, hai bên trao đổi cổng UDP động và khóa gửi riêng cho mỗi chiều qua TLS. VoiceUdp dùng AES-256-GCM để bảo vệ từng khối PCM. Gói bị sửa, trùng hay đến trễ bị bỏ qua. Nếu mạng chặn UDP, cuộc gọi có thể không nghe được dù vẫn nhắn tin bình thường.

Hai ứng dụng là hai điểm cuối TLS 1.3. Mã mời chứa IP, cổng, dấu vân tay chứng chỉ và bí mật dùng để vào phòng. Chuyển mã qua kênh riêng đã xác thực với đúng người nhận. Không đăng mã lên nhóm hoặc đưa vào ảnh chụp. Hủy phòng và tạo mã mới nếu nghi ngờ lộ mã. Mã sẽ không còn dùng được sau khi ghép phòng. Thao tác sao chép có thể để lại mã trong lịch sử clipboard.

Ứng dụng không ghi lịch sử trò chuyện. Mỗi lần tạo phòng, JDK tạo kho khóa tạm có mật khẩu, nạp vào bộ nhớ và xóa tệp sau khi nạp. Không có xác minh danh tính lâu dài, chống chụp màn hình hoặc xóa bộ nhớ an toàn. Đây là bản đồ án chạy trong LAN. Không mở cổng ra Internet để dùng cho dữ liệu nhạy cảm.
