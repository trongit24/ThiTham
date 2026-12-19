package vn.thitham;

import javax.sound.sampled.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.function.Consumer;

final class Voice implements AutoCloseable {
    private static final AudioFormat PCM = new AudioFormat(16000, 16, 1, true, false);
    private final ArrayBlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(8);
    private TargetDataLine mic;
    private SourceDataLine speaker;
    private volatile boolean stopped;
    volatile boolean muted;

    void start(Consumer<byte[]> transmit, Runnable onFailure) throws LineUnavailableException {
        speaker = AudioSystem.getSourceDataLine(PCM);
        speaker.open(PCM, 3200);
        mic = AudioSystem.getTargetDataLine(PCM);
        mic.open(PCM, 3200);
        speaker.start();
        mic.start();
        Thread.startVirtualThread(() -> {
            while (!stopped) {
                byte[] block = new byte[VoiceUdp.PCM_SIZE]; // 20 ms âm thanh
                if (mic.read(block, 0, block.length) != block.length) break;
                if (!muted && !stopped) transmit.accept(block);
            }
            if (!stopped) onFailure.run();
        });
        Thread.startVirtualThread(() -> {
            try {
                while (!stopped) {
                    var block = queue.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS);
                    if (block != null) speaker.write(block, 0, block.length);
                }
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        });
    }

    void play(byte[] data) { queue.offer(data); }

    @Override public void close() {
        stopped = true;
        if (mic != null) mic.close();
        if (speaker != null) speaker.close();
    }
}
