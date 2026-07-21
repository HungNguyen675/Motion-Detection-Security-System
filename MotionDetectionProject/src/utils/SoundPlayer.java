package utils;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

public class SoundPlayer {

    public static void playAlarm() {
        // Chạy luồng ngầm (Thread) riêng để tiếng kêu không làm giật lag Camera
        new Thread(() -> {
            try {
                // Tần số lấy mẫu tiêu chuẩn (8000 mẫu âm thanh/giây)
                float sampleRate = 8000f;
                // Khởi tạo kênh phát thanh 8-bit, Mono
                AudioFormat format = new AudioFormat(sampleRate, 8, 1, true, false);
                SourceDataLine line = AudioSystem.getSourceDataLine(format);

                line.open(format);
                line.start();

                byte[] buffer = new byte[1];

                // Chạy vòng lặp đúng 8000 lần = Phát âm thanh trong ĐÚNG 1 GIÂY
                for (int i = 0; i < 8000; i++) {
                    // Cứ mỗi 1/8 giây (1000 mẫu), đổi tần số 1 lần để tạo tiếng hú cao thấp đan xen
                    double frequency = ((i / 1000) % 2 == 0) ? 1000.0 : 1500.0;

                    // Dùng hàm Lượng giác Sine để tự tổng hợp Sóng âm điện tử
                    double angle = i / (sampleRate / frequency) * 2.0 * Math.PI;
                    buffer[0] = (byte) (Math.sin(angle) * 127.0); // 127 là âm lượng Max của chuẩn 8-bit

                    // Đẩy sóng âm ra loa phần cứng
                    line.write(buffer, 0, 1);
                }

                line.drain();
                line.stop();
                line.close();

            } catch (Exception e) {
                System.out.println("Loi phat am thanh: " + e.getMessage());
            }
        }).start();
    }
}