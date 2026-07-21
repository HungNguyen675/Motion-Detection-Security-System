package core;

import config.AppConfig;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import java.util.ArrayList;
import java.util.List;
import org.opencv.imgcodecs.Imgcodecs;
import utils.DatabaseHelper;
import utils.SoundPlayer;
import utils.TelegramNotifier;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class MotionProcessor {
    // Khai báo Ma trận (Mat) ở mức Class để dùng lại.
    // Tránh việc khai báo mới 30 lần mỗi giây làm tràn bộ nhớ rác (Garbage Collector quá tải)
    private Mat previousFrame; // Lưu ảnh nền
    private Mat grayFrame;     // Lưu ảnh nền
    private Mat difference;    // Kết quả trừ 2 ma trận
    private Mat thresholdImg;  // Ảnh đã cắt ngưỡng
    private long firstFrameTime = 0;
    public boolean hasNewAlarm = false;
    // Biến lưu thời điểm bắt đầu đếm chuyển động liên tục
    private long continuousMotionStartTime = 0;

    // Biến thời gian dùng cho thuật toán Cooldown
    private long lastCaptureTime = 0;
    // Biến lưu khoảnh khắc cuối cùng thuật toán nhìn thấy người
    private long lastMotionDetectedTime = 0;

    public MotionProcessor() {
        previousFrame = new Mat();
        grayFrame = new Mat();
        difference = new Mat();
        thresholdImg = new Mat();
    }

    // Hàm nhận vào ảnh thô và trả ra ảnh đã vẽ khung đỏ
    public Mat process(Mat frame) {
        // BƯỚC 1: TIỀN XỬ LÝ (PRE-PROCESSING)
        // Chuyển ảnh màu BGR sang ảnh Xám (Grayscale)
        Imgproc.cvtColor(frame, grayFrame, Imgproc.COLOR_BGR2GRAY);

        // Gaussian Blur: Làm mờ ảnh để khử nhiễu (noise)
        Imgproc.GaussianBlur(grayFrame, grayFrame, new Size(AppConfig.BLUR_SIZE, AppConfig.BLUR_SIZE), 0);

        if (firstFrameTime == 0) {
            firstFrameTime = System.currentTimeMillis(); // Bắt đầu bấm giờ lúc bật Cam
        }
        // Bỏ qua 3000ms (3 giây) đầu tiên chờ camera phần cứng ổn định độ sáng
        if (System.currentTimeMillis() - firstFrameTime < 3000) {
            grayFrame.copyTo(previousFrame); // Liên tục lấy nền mới nhất

            // In chữ màu Xanh báo hiệu cho người dùng biết là đang chờ
            Imgproc.putText(frame, "HE THONG DANG WARM-UP (CHONG NHIEU)..", new Point(10, 30),
                    Imgproc.FONT_HERSHEY_SIMPLEX, 1, new Scalar(0, 255, 0), 2);
            return frame; // Thoát vòng lặp, chưa cho phép báo động
        }

        // Khởi tạo: Nếu đây là khung hình đầu tiên, lưu ngay làm ảnh nền rồi bỏ qua
        if (previousFrame.empty()) {
            grayFrame.copyTo(previousFrame);
            return frame; // Trả ảnh gốc chưa xử lý về cho lần lặp đầu
        }

        // BƯỚC 2: TOÁN HỌC MẢNG (BACKGROUND SUBTRACTION)
        // Trị tuyệt đối hiệu của 2 ma trận: |Ảnh cũ - Ảnh mới|
        Core.absdiff(previousFrame, grayFrame, difference);

        Scalar meanDiff = Core.mean(difference);

        // Nếu độ lệch trung bình > 10
        if (meanDiff.val[0] > 10) {
            // Ép camera làm quen ngay lập tức với môi trường ánh sáng mới
            grayFrame.copyTo(previousFrame);
            // Hủy bỏ việc tìm chuyển động ở khung hình này
            return frame;
        }

        // BƯỚC 3: PHÂN NGƯỠNG (THRESHOLDING)
        // Điểm ảnh nào khác biệt > 25 sẽ ép thành Trắng (255), còn lại ép về Đen (0)
        Imgproc.threshold(difference, thresholdImg, AppConfig.THRESHOLD_VALUE, 255, Imgproc.THRESH_BINARY);

        // Làm giãn nở để các khối trắng đứt gãy nối liền lại với nhau
        Imgproc.dilate(thresholdImg, thresholdImg, new Mat(), new Point(-1, -1), AppConfig.DILATE_ITERATIONS);

        // BƯỚC 4: TÌM ĐƯỜNG VIỀN (CONTOURS)
        List<MatOfPoint> contours = new ArrayList<>();
        Mat hierarchy = new Mat();
        Imgproc.findContours(thresholdImg, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE);

        // --- THUẬT TOÁN TÌM KHỐI CHUYỂN ĐỘNG LỚN NHẤT (CHỐNG VỠ KHUNG) ---
        double maxArea = 0;
        Rect maxRect = null; // Lưu lại tọa độ của cái khung to nhất

        // Bổ sung: Tính tổng diện tích của toàn bộ khung hình camera
        double totalCameraArea = frame.cols() * frame.rows();

        // Quét tất cả các viền bao quanh khối trắng
        for (MatOfPoint contour : contours) {
            double area = Imgproc.contourArea(contour);

            // LỌC THÔNG MINH KÉP:
            // 1. Lớn hơn 500: Bỏ qua rác nhỏ, ruồi muỗi.
            // 2. Nhỏ hơn 80% (0.8): Chống báo động giả khi Bật/Tắt đèn điện toàn phòng.
            if (area > 500 && area < (totalCameraArea * 0.8)) {

                // Nếu tìm thấy khối to hơn khối hiện tại, thì cập nhật lại
                if (area > maxArea) {
                    maxArea = area;
                    maxRect = Imgproc.boundingRect(contour);
                }
            }
        }

        // Di chuyển việc lấy Thời gian hiện tại ra bên ngoài để cả if và else đều dùng được
        long currentTime = System.currentTimeMillis();
        // BƯỚC 5: VẼ KHUNG ĐỎ + ĐẾM THỜI GIAN CHUYỂN ĐỘNG LIÊN TỤC
        if (maxRect != null) {

            // MỚI THÊM 1: Cập nhật lại khoảnh khắc cuối cùng camera vẫn còn nhìn thấy bạn
            lastMotionDetectedTime = currentTime;
            Imgproc.rectangle(frame, new Point(maxRect.x, maxRect.y), new Point(maxRect.x + maxRect.width, maxRect.y + maxRect.height), new Scalar(0, 0, 255), 2);

            if (continuousMotionStartTime == 0) {
                continuousMotionStartTime = currentTime;
            }
            long motionDuration = currentTime - continuousMotionStartTime;
            Imgproc.putText(frame, "PHAT HIEN: " + (motionDuration / 1000) + "s", new Point(10, 30), Imgproc.FONT_HERSHEY_SIMPLEX, 1, new Scalar(0, 165, 255), 2);
            if (motionDuration >= 3000) {
                Imgproc.putText(frame, "CANH BAO XAM NHAP!", new Point(10, 70), Imgproc.FONT_HERSHEY_SIMPLEX, 1, new Scalar(0, 0, 255), 2);
                if (currentTime - lastCaptureTime > 5000) {
                    lastCaptureTime = currentTime;
                    LocalDateTime now = LocalDateTime.now();
                    String timeString = now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
                    String fileNameSafe = now.format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
                    String imagePath = "CanhBao_" + fileNameSafe + ".jpg";
                    Imgcodecs.imwrite(imagePath, frame);
                    DatabaseHelper.saveLog(timeString, imagePath);
                    SoundPlayer.playAlarm();
                    TelegramNotifier.sendAlertWithPhoto(imagePath);

                    this.hasNewAlarm = true;
                }
            }
        } else {
            // 4.Nếu khung hình vắng lặng (Không có chuyển động) -> Hủy đồng hồ về 0
            if (currentTime - lastMotionDetectedTime > 1000) {
                continuousMotionStartTime = 0;
            }
        }

        // Cập nhật lại khung hình nền cho lần lặp sát phía sau
        grayFrame.copyTo(previousFrame);

        return frame;
    }
}
