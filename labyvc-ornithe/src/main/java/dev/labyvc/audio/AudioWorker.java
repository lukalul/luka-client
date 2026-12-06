package dev.labyvc.audio;

import dev.labyvc.VoiceChatModule;
import dev.labyvc.audio.device.DeviceType;
import dev.labyvc.channel.VoiceChatController;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public abstract class AudioWorker {
    public final ExecutorService executor;
    public final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    public final DeviceType type;
    public volatile Future<?> loopFuture;
    public final VoiceAudioManager manager;

    protected AudioWorker(VoiceAudioManager manager) {
        this.manager = manager;
        this.type = this instanceof SpeakerWorker ? DeviceType.OUTPUT : DeviceType.INPUT;
        executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, this instanceof SpeakerWorker ? "LabyVC-Speaker" : "LabyVC-Mic");
            thread.setDaemon(true);
            return thread;
        });
    }

    public void requestClose() {
        tasks.add(() -> {
            try { closeDevice(); } catch (Exception ignored) { }
        });
    }

    public void closeDevice() {
        if (VoiceChatController.INSTANCE != null && VoiceChatModule.INSTANCE.isEnabled()) {
            VoiceChatController.findAuthenticatedSender();
        }
    }

    public void tick() {
        Runnable task;
        while ((task = tasks.poll()) != null) task.run();
        processFrame();
    }

    public void runLoop() {
        try {
            synchronized (this) {
            }
            if (VoiceChatController.INSTANCE != null && VoiceChatModule.INSTANCE.isEnabled())
                VoiceChatController.findAuthenticatedSender();
            while (loopFuture != null && !loopFuture.isDone() && !Thread.currentThread().isInterrupted()) {
                if (this instanceof MicrophoneWorker && !((MicrophoneWorker) this).isEncoderOpen()) break;
                long interval = this instanceof MicrophoneWorker
                        ? (manager.captureDevice == null ? 500L : 5L)
                        : (manager.outputDevice == null ? 500L : 20L);
                long start = System.nanoTime();
                tick();
                long remaining = interval * 1000000L - (System.nanoTime() - start);
                if (remaining > 0L) Thread.sleep(remaining / 1000000L, (int) (remaining % 1000000L));
            }
            closeDevice();
        } catch (Exception exception) {
            exception.printStackTrace();
            closeDevice();
        }
    }

    public synchronized void start() {
        if (loopFuture != null && !loopFuture.isDone()) return;
        if (loopFuture != null) loopFuture.cancel(true);
        loopFuture = executor.submit(this::runLoop);
    }

    public void enqueueTick() {
        tasks.add(this::tick);
    }

    public abstract void processFrame();
}
