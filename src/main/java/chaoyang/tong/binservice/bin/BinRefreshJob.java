package chaoyang.tong.binservice.bin;

import java.io.IOException;
import java.nio.file.Path;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Downloads and parses the BIN file on the weekly schedule (and at startup if enabled).
 * A failed refresh is logged and the previously loaded list stays in use.
 */
@Component
public class BinRefreshJob {

    private static final Logger log = LoggerFactory.getLogger(BinRefreshJob.class);

    private final BinFileSource source;
    private final BinFileParser parser;
    private final BinStore store;
    private final BinProperties properties;

    BinRefreshJob(BinFileSource source, BinFileParser parser, BinStore store, BinProperties properties) {
        this.source = source;
        this.parser = parser;
        this.store = store;
        this.properties = properties;
    }

    @EventListener(ApplicationReadyEvent.class)
    void onStartup() {
        if (!properties.schedule().onStartup()) {
            return;
        }
        if (!refreshSafely()) {
            loadLatestLocalFile();
        }
    }

    @Scheduled(cron = "${bin.schedule.cron}", zone = "${bin.schedule.zone}")
    void onSchedule() {
        refreshSafely();
    }

    /** Downloads the latest file, parses it and makes it the current list. */
    public synchronized BinFile refresh() throws IOException, InterruptedException {
        Path file = source.fetch();
        return load(file);
    }

    private BinFile load(Path file) throws IOException {
        BinFile parsed = parser.parse(file);
        if (parsed.bins().isEmpty()) {
            throw new BinFileFormatException("BIN file has no valid records: " + file);
        }
        store.replace(parsed, file.getFileName().toString());
        log.info("Loaded {} BIN records dated {} from {} ({} skipped)",
                parsed.bins().size(), parsed.fileDate(), file, parsed.skipped());
        return parsed;
    }

    private boolean refreshSafely() {
        if (!source.isConfigured()) {
            log.warn("bin.sftp.host is not set; skipping BIN file download");
            return false;
        }
        try {
            refresh();
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("BIN file refresh interrupted");
        } catch (Exception e) {
            log.error("BIN file refresh failed; keeping the previously loaded list", e);
        }
        return false;
    }

    private void loadLatestLocalFile() {
        try {
            Path latest = source.latestLocalFile();
            if (latest != null) {
                load(latest);
            }
        } catch (Exception e) {
            log.error("Could not load the last downloaded BIN file", e);
        }
    }
}
