package com.akashic.mirrorprogress.swap;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * One line per swap in {@code logs/trocas-AAAA-MM.log}, written off the main thread. Purely an audit trail ("where
 * did my items go?"): the safety of the data never depends on it.
 */
public final class SwapJournal {

    private final Path folder;
    private final Logger logger;
    /** One virtual thread, so lines keep their order and a slow disk never blocks a platform thread. */
    private final ExecutorService writer =
        Executors.newSingleThreadExecutor(Thread.ofVirtual().name("MirrorProgress-registro").factory());
    private volatile boolean enabled;

    public SwapJournal(Path dataFolder, Logger logger, boolean enabled) {
        this.folder = dataFolder.resolve("logs");
        this.logger = logger;
        this.enabled = enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public void log(String line) {
        if (!enabled) {
            return;
        }
        Date now = new Date();
        String text = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(now) + " | " + line + System.lineSeparator();
        Path file = folder.resolve("trocas-" + new SimpleDateFormat("yyyy-MM").format(now) + ".log");
        writer.execute(() -> {
            try {
                Files.createDirectories(folder);
                Files.write(file, text.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
            } catch (IOException e) {
                logger.warning("Não foi possível escrever no registro de trocas: " + e.getMessage());
            }
        });
    }

    public void close() {
        writer.shutdown();
        try {
            writer.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
