package vn.thitham;

import javafx.application.Platform;
import javax.sound.sampled.*;
import java.io.ByteArrayOutputStream;
import java.util.function.Consumer;

// PCM giống cuộc gọi, tối đa 20 giây. Chỉ phát khi người dùng bấm nghe.
final class VoiceNote {
    static final int LIMIT = 20 * 32000;
    private static final AudioFormat PCM = new AudioFormat(16000,16,1,true,false);
    private volatile boolean stopped;
    private volatile DataLine device;

    void record(Consumer<byte[]> ready) {
        Thread.startVirtualThread(() -> {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            try (TargetDataLine mic = AudioSystem.getTargetDataLine(PCM)) {
                device = mic;
                mic.open(PCM);
                mic.start();
                byte[] block = new byte[640];
                while (!stopped && data.size() < LIMIT) {
                    int n = mic.read(block,0,block.length);
                    if (n <= 0) break;
                    data.write(block,0,n);
                }
            } catch (Exception e) { if (!stopped) data.reset(); }
            Platform.runLater(() -> ready.accept(data.toByteArray()));
        });
    }

    void play(byte[] data, Consumer<Boolean> finished) {
        Thread.startVirtualThread(() -> {
            try (SourceDataLine speaker = AudioSystem.getSourceDataLine(PCM)) {
                device = speaker;
                speaker.open(PCM);
                if (stopped) return;
                speaker.start();
                for (int i = 0; i < data.length && !stopped; i += 3200)
                    speaker.write(data, i, Math.min(3200, data.length - i));
                if (!stopped) speaker.drain();
                Platform.runLater(() -> finished.accept(true));
            } catch (Exception e) { Platform.runLater(() -> finished.accept(false)); }
        });
    }

    void stop() {
        stopped = true;
        DataLine line = device;
        if (line != null) Thread.startVirtualThread(line::close);
    }
}
