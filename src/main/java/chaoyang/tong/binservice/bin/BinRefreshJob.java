package chaoyang.tong.binservice.bin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

/**
 * Keeps the BIN list current.
 *
 * <p>At startup it loads the newest BIN file already on disk; only if there is none, or it can't be
 * read, does it download one from Fiserv. If that download fails it retries with exponential
 * back-off ({@code bin.download.retry-initial-delay}, doubling up to {@code retry-max-delay}) until a
 * file is loaded. From then on it checks Fiserv every {@code bin.download.check-interval} (7 days by
 * default), counted from startup, and downloads the newest file only if it was modified after the one
 * in use. A failed weekly check is logged and the loaded list stays in use.
 */
@Component
public class BinRefreshJob {

    private static final Logger log = LoggerFactory.getLogger(BinRefreshJob.class);

    private final BinSource source;
    private final BinFileParser parser;
    private final BinStore store;
    private final TaskScheduler scheduler;
    private final Duration checkInterval;
    private final Duration retryInitialDelay;
    private final Duration retryMaxDelay;

    /** Last-modified time of the file in use; {@code null} until one is loaded. */
    private FileTime loadedFileTime;

    BinRefreshJob(BinSource source, BinFileParser parser, BinStore store, TaskScheduler scheduler,
            BinProperties properties) {
        this.source = source;
        this.parser = parser;
        this.store = store;
        this.scheduler = scheduler;
        this.checkInterval = properties.download().checkInterval();
        this.retryInitialDelay = properties.download().retryInitialDelay();
        this.retryMaxDelay = properties.download().retryMaxDelay();
    }

    @EventListener(ApplicationReadyEvent.class)
    void onStartup() {
        if (!loadLatestLocalFile()) {
            downloadUntilLoaded(retryInitialDelay);
        }
        scheduler.scheduleAtFixedRate(this::checkForNewFile, Instant.now().plus(checkInterval), checkInterval);
        log.info("Checking Fiserv for a new BIN file every {}", checkInterval);
    }

    /**
     * Downloads the newest file from Fiserv if it is newer than the one in use, and loads it.
     *
     * @return whether a new file was loaded
     */
    public synchronized boolean refresh() throws IOException, InterruptedException {
        Optional<Path> downloaded = source.fetchIfNewer(loadedFileTime);
        if (downloaded.isEmpty()) {
            log.info("No new BIN file on the server");
            return false;
        }
        Path file = downloaded.get();
        try {
            load(file);
        } catch (IOException | RuntimeException e) {
            // Don't keep a file that can't be used: it would be picked at the next startup.
            Files.deleteIfExists(file);
            throw e;
        }
        return true;
    }

    void checkForNewFile() {
        if (!source.isConfigured()) {
            log.warn("bin.sftp.host is not set; skipping BIN file download");
            return;
        }
        try {
            refresh();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("BIN file download interrupted");
        } catch (Exception e) {
            log.error("BIN file download failed; keeping the loaded list", e);
        }
    }

    /**
     * Downloads a file when none is loaded, retrying with exponential back-off until one is.
     *
     * @param retryDelay wait before the next attempt if this one fails
     */
    void downloadUntilLoaded(Duration retryDelay) {
        if (!source.isConfigured()) {
            log.warn("bin.sftp.host is not set; no BIN file is loaded and none can be downloaded");
            return;
        }
        if (!isLoaded()) {
            checkForNewFile();
        }
        if (isLoaded()) {
            return;
        }
        Duration wait = min(retryDelay, retryMaxDelay);
        Duration nextWait = min(wait.multipliedBy(2), retryMaxDelay);
        log.warn("No BIN file loaded; retrying the download in {}", wait);
        scheduler.schedule(() -> downloadUntilLoaded(nextWait), Instant.now().plus(wait));
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    private synchronized boolean isLoaded() {
        return loadedFileTime != null;
    }

    /** Loads the newest local file; returns false if there is none or it can't be loaded. */
    private boolean loadLatestLocalFile() {
        try {
            Path latest = source.latestLocalFile();
            if (latest == null) {
                log.info("No local BIN file; downloading one from Fiserv");
                return false;
            }
            load(latest);
            return true;
        } catch (Exception e) {
            log.error("Could not load the local BIN file; downloading one from Fiserv", e);
            return false;
        }
    }

    private synchronized void load(Path file) throws IOException {
        Bins parsed = parser.parse(file);
        if (parsed.getBins().isEmpty()) {
            throw new BinFileFormatException("BIN file has no valid records: " + file);
        }
        store.replace(parsed, file.getFileName().toString());
        loadedFileTime = Files.getLastModifiedTime(file);
        log.info("Loaded {} BIN records dated {} from {} ({} skipped)",
                parsed.getBins().size(), parsed.fileDate(), file, parsed.skipped());
    }
}
