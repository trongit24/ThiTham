# Thì Thầm

Ứng dụng JavaFX để hai người nhắn tin và gọi thoại trực tiếp trên mạng nội bộ. Không cần máy chủ riêng hoặc cơ sở dữ liệu.

## Chạy trong IntelliJ IDEA

Mở thư mục ThiTham chứa pom.xml, chọn JDK 21 và nạp dự án Maven. Đợi IntelliJ tải xong thư viện JavaFX. Trong src/main/java/vn/thitham, mở tệp Java rồi bấm tam giác xanh cạnh main() và chọn Run.

- **Main.java** mở một cửa sổ. Khi dùng hai máy, mỗi máy chạy Main một lần.
- **Demo.java** mở hai cửa sổ A và B trên cùng máy. Mỗi cửa sổ có bộ điều khiển và kết nối riêng.

1. Tại cửa sổ A, nhập tên An, chọn 127.0.0.1 rồi bấm **Tạo phòng riêng**.
2. Khi thấy **Đang chờ người tham gia**, bấm **Sao chép mã mời**.
3. Tại cửa sổ B, nhập tên Bình, chọn 127.0.0.1, dán mã rồi bấm **Tham gia phòng**.
4. Nhấn Enter để gửi tin. Thử **Gọi thoại** và **Từ chối**. Khi rời phòng, cần tạo mã mới để kết nối lại.

## Tìm người đang chờ

Ở máy tạo phòng, chọn IP LAN của card mạng đang dùng, đánh dấu **Cho phép tìm thấy trên LAN** rồi tạo phòng. Tùy chọn này mặc định tắt và được đặt lại khi rời phòng. Trên máy kia, chọn IP LAN của chính máy đó và bấm **Tìm người trong LAN**. Chọn người rồi dán mã mời đã nhận riêng. Dùng **Bỏ chọn** để quay lại nhập trực tiếp. Mỗi lần tìm lấy danh sách mới trong khoảng 1,2 giây.

Nếu thử hai cửa sổ trên cùng máy, giữ 127.0.0.1 ở cả hai bên. Khi đó truy vấn chỉ chạy trên máy này. Khi dùng địa chỉ LAN, truy vấn UDP broadcast đến cổng 45831 của mạng con. Chỉ người đã đồng ý và đang chờ mới trả về tên, IP và cổng TCP. Không gửi mã mời hay khóa trong gói tìm kiếm. Kết quả tìm không chứng minh danh tính. Nếu mạng chặn broadcast hoặc cổng đang bận, dùng mã mời trực tiếp.

## Trao đổi trong phòng

- Chọn ảnh PNG/JPEG bằng **Chọn ảnh**, hoặc **Bỏ ảnh** để dùng chữ đầu của tên. Ảnh được cắt vuông và gửi dưới dạng RGB 80 × 80 qua TLS. **Tối** và **Sáng** chỉ đổi màu của cửa sổ hiện tại.
- Chọn **Emoji**, **Trả lời** hoặc **Thu hồi** trên tin do mình gửi. Thu hồi thay nội dung và phần trích dẫn trên hai cửa sổ còn kết nối, không xóa được bản sao lưu bên ngoài.
- **Đang nhập** không truyền bản nháp. **Đã gửi** là đã ghi vào luồng TLS, **Đã nhận** là ứng dụng bên kia nhận tin, **Đã xem** là tin xuất hiện trong vùng nhìn thấy của cửa sổ đang có tiêu điểm.
- **Ghi âm** bắt đầu thu. Bấm **Gửi** để gửi sớm, **Hủy ghi** để bỏ. Đủ 20 giây thì gửi tự động. Bấm **Nghe** hoặc **Dừng** trên tin. Dùng riêng với cuộc gọi trực tiếp.
- **Kết bạn** trong phòng gửi lời mời. Nếu đồng ý, cả hai lưu tên và IP tại máy theo tên hiển thị của mình. **Chặn** kết thúc phiên. Nhập tên cũ, mở **Danh bạ** để lọc, tìm lại trên LAN, xóa hoặc bỏ chặn. Chưa thấy phòng không đồng nghĩa người đó ngoại tuyến. IP có thể đổi và tên có thể trùng. Danh bạ không thay thế mã mời hay xác thực danh tính.
- **Gửi tệp** cho người đang kết nối. Mỗi phòng chuyển một tệp mỗi lần, tối đa 512 MiB. Chỉ khi đối phương chọn **Nhận tệp** và chọn một tên mới, nội dung mới được gửi từng khối 32 KiB qua TLS. Theo dõi phần trăm và tốc độ trung bình. Có thể từ chối hoặc hủy. Bên nhận kiểm tra kích thước và SHA-256 trước khi lưu. Tệp đã nhận nằm trên đĩa ở dạng thường, nên chỉ nhận và mở tệp từ người tin cậy.

## Thử giọng nói trên hai máy

Mở dự án bằng IntelliJ trên hai máy dùng JDK 21. Chạy **Main.java** trên từng máy. Máy tạo chọn IP mạng LAN của mình, ví dụ 192.168.1.10. Địa chỉ 127.0.0.1 chỉ dùng trong cùng một máy. Mạng phải cho phép hai máy kết nối trực tiếp. Hai bên dùng tai nghe và cần mic, loa mặc định hỗ trợ PCM mono 16 kHz, 16 bit. Hai cửa sổ cùng dùng một mic và loa trên một máy có thể gây vọng âm hoặc tranh chấp thiết bị.

Chọn **Gọi thoại** rồi chọn **Nghe máy** ở đầu kia. Thử tắt mic, bật mic và kết thúc. Nếu không mở được thiết bị, kiểm tra thiết bị mặc định và quyền truy cập mic. Cuộc gọi chờ tối đa khoảng 30 giây.

## Giao diện và kiểm thử

- Trong Scene Builder, chọn File → Open và mở src/main/resources/chat.fxml. Khi chỉnh bố cục, giữ fx:id và tên hàm onAction. Màu sắc nằm trong theme.css.
- Trong IntelliJ, mở src/test/java/vn/thitham/RoomTest.java và bấm Run cạnh tên lớp để chạy các kiểm thử. TransferTest.java kiểm tra truyền tệp, từ chối, hủy và đối chiếu SHA-256.
- Controller.java quản lý giao diện và trạng thái gọi. Room.java xử lý kết nối và khung dữ liệu. Identity.java tạo và kiểm tra chứng chỉ. Voice.java thu phát âm thanh. VoiceUdp.java xử lý thoại UDP mã hóa. Discovery.java tìm người đang chờ trên mạng nội bộ.
- Chat.java quản lý tin nhắn, trích dẫn, thu hồi và xác nhận đã nhận hoặc đã xem. VoiceNote.java thu và phát đoạn ghi âm. Contacts.java lưu tên, IP và trạng thái chặn. FileTransfer.java xử lý đề nghị nhận tệp, truyền từng khối và đối chiếu SHA-256.
- RoomTest.java kiểm tra mã sai, giới hạn hai người, văn bản tiếng Việt, tín hiệu cuộc gọi và 50 khối PCM tổng hợp mỗi chiều qua UDP, lọc gói sai và tìm người trên địa chỉ vòng lặp. Các phép thử này không kiểm tra chất lượng mic và loa.

## Giới hạn bảo mật

Hai bên cần dùng cùng phiên bản. Tin nhắn, ghi âm, tệp, ảnh đại diện và tín hiệu gọi đi qua TCP với TLS 1.3. Mỗi lần gọi, hai bên trao đổi cổng UDP động và khóa gửi riêng cho mỗi chiều qua TLS. VoiceUdp dùng AES-256-GCM để bảo vệ từng khối PCM. Gói bị sửa, trùng hay đến trễ bị bỏ qua. Nếu mạng chặn UDP, cuộc gọi có thể không nghe được dù vẫn nhắn tin bình thường.

Hai ứng dụng là hai điểm cuối TLS 1.3. Mã mời chứa IP, cổng, dấu vân tay chứng chỉ và bí mật dùng để vào phòng. Chuyển mã qua kênh riêng đã xác thực với đúng người nhận. Không đăng mã lên nhóm hoặc đưa vào ảnh chụp. Hủy phòng và tạo mã mới nếu nghi ngờ lộ mã. Mã sẽ không còn dùng được sau khi ghép phòng. Thao tác sao chép có thể để lại mã trong lịch sử clipboard.

Ứng dụng không ghi lịch sử trò chuyện. Mỗi lần tạo phòng, JDK tạo kho khóa tạm có mật khẩu, nạp vào bộ nhớ và xóa tệp sau khi nạp. Không có xác minh danh tính lâu dài, chống chụp màn hình hoặc xóa bộ nhớ an toàn. Đây là bản đồ án chạy trong LAN. Không mở cổng ra Internet để dùng cho dữ liệu nhạy cảm.
