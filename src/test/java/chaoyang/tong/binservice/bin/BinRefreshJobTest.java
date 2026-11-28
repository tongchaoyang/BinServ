package chaoyang.tong.binservice.bin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.util.concurrent.ScheduledFuture;

import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.Trigger;

class BinRefreshJobTest {

    private static final Path SAMPLE = Path.of("src/test/resources/fiserv-bin-sample.txt");
    private static final FileTime WEEK_1 = FileTime.from(Instant.parse("2026-11-23T10:00:00Z"));
    private static final FileTime WEEK_2 = FileTime.from(Instant.parse("2026-11-30T10:00:00Z"));

    @TempDir
    Path dir;

    private final RecordingScheduler scheduler = new RecordingScheduler();
    private final BinStore store = new BinStore();
    private FakeSource source;
    private BinRefreshJob job;

    @BeforeEach
    void setUp() {
        source = new FakeSource(dir);
        BinProperties properties = new BinProperties(new BinProperties.Download(
                dir.toString(), Duration.ofDays(7), Duration.ofMinutes(1), Duration.ofMinutes(5)), null, null);
        job = new BinRefreshJob(source, new BinFileParser(), store, scheduler, properties);
    }

    @Test
    void startupUsesLocalFileWithoutDownloading() throws IOException {
        source.local = copy(SAMPLE, "bin-2026-11-23.txt", WEEK_1);
        source.remote(SAMPLE, WEEK_2);

        job.onStartup();

        assertThat(store.snapshot().bins()).hasSize(120);
        assertThat(store.snapshot().source()).isEqualTo("bin-2026-11-23.txt");
        assertThat(source.downloads).isZero();
        assertThat(scheduler.retries).isEmpty();
    }

    @Test
    void schedulesWeeklyCheckFromStartup() {
        job.onStartup();

        assertThat(scheduler.fixedRatePeriods).containsExactly(Duration.ofDays(7));
        assertThat(scheduler.fixedRateDelays).containsExactly(Duration.ofDays(7).toMinutes());
    }

    @Test
    void retriesStartupDownloadWithExponentialBackoffUntilItSucceeds() throws IOException {
        source.remote(SAMPLE, WEEK_1);
        source.failuresLeft = 5;

        job.onStartup();
        while (!scheduler.retries.isEmpty()) {
            scheduler.runNextRetry();
        }

        // Waits double from 1 minute and are capped at the 5-minute maximum.
        assertThat(scheduler.retryDelays).containsExactly(1L, 2L, 4L, 5L, 5L);
        assertThat(source.sinceValues).hasSize(6);
        assertThat(source.downloads).isEqualTo(1);
        assertThat(store.snapshot().bins()).hasSize(120);
    }

    @Test
    void stopsRetryingOnceAFileIsLoaded() throws IOException {
        source.remote(SAMPLE, WEEK_1);
        source.failuresLeft = 1;
        job.onStartup();
        source.failuresLeft = 0;
        job.checkForNewFile();

        scheduler.runNextRetry();

        assertThat(scheduler.retries).isEmpty();
        assertThat(source.downloads).isEqualTo(1);
    }

    @Test
    void startupDownloadsWhenThereIsNoLocalFile() throws IOException {
        source.remote(SAMPLE, WEEK_1);

        job.onStartup();

        assertThat(store.snapshot().bins()).hasSize(120);
        assertThat(source.sinceValues).containsExactly((FileTime) null);
        assertThat(source.downloads).isEqualTo(1);
    }

    @Test
    void startupDownloadsWhenLocalFileIsUnreadable() throws IOException {
        source.local = Files.writeString(dir.resolve("bin-2026-11-23.txt"), "not a BIN file\n");
        source.remote(SAMPLE, WEEK_1);

        job.onStartup();

        assertThat(store.snapshot().bins()).hasSize(120);
        assertThat(source.downloads).isEqualTo(1);
    }

    @Test
    void weeklyCheckSkipsWhenServerFileIsNotNewer() throws IOException {
        source.local = copy(SAMPLE, "bin-2026-11-23.txt", WEEK_1);
        source.remote(SAMPLE, WEEK_1);
        job.onStartup();

        job.checkForNewFile();

        assertThat(source.sinceValues).containsExactly(WEEK_1);
        assertThat(source.downloads).isZero();
        assertThat(store.snapshot().source()).isEqualTo("bin-2026-11-23.txt");
    }

    @Test
    void weeklyCheckLoadsNewerServerFile() throws IOException {
        source.local = copy(SAMPLE, "bin-2026-11-23.txt", WEEK_1);
        job.onStartup();
        source.remote(SAMPLE, WEEK_2);

        job.checkForNewFile();

        assertThat(source.downloads).isEqualTo(1);
        assertThat(store.snapshot().source()).isEqualTo("download-1.txt");

        job.checkForNewFile();
        assertThat(source.sinceValues).containsExactly(WEEK_1, WEEK_2);
        assertThat(source.downloads).isEqualTo(1);
    }

    @Test
    void unusableDownloadIsDeletedAndLoadedListKept() throws Exception {
        source.local = copy(SAMPLE, "bin-2026-11-23.txt", WEEK_1);
        job.onStartup();
        source.remote(Files.writeString(dir.resolve("broken.txt"), "H2026-11-30\nT000000000\n"), WEEK_2);

        assertThatThrownBy(() -> job.refresh()).isInstanceOf(BinFileFormatException.class);

        assertThat(dir.resolve("download-1.txt")).doesNotExist();
        assertThat(store.snapshot().source()).isEqualTo("bin-2026-11-23.txt");
    }

    @Test
    void doesNotDownloadWhenSftpIsNotConfigured() {
        source.configured = false;

        job.onStartup();

        assertThat(source.sinceValues).isEmpty();
        assertThat(store.snapshot().bins()).isEmpty();
        assertThat(scheduler.retries).isEmpty();
    }

    private Path copy(Path from, String name, FileTime modified) throws IOException {
        Path to = Files.copy(from, dir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
        Files.setLastModifiedTime(to, modified);
        return to;
    }

    /** Stands in for the SFTP server: one remote file with a modification time. */
    private static final class FakeSource implements BinSource {

        private final Path dir;
        boolean configured = true;
        Path local;
        int failuresLeft;
        private Path remoteFile;
        private FileTime remoteTime;
        final List<FileTime> sinceValues = new ArrayList<>();
        int downloads;

        FakeSource(Path dir) {
            this.dir = dir;
        }

        void remote(Path file, FileTime modified) {
            remoteFile = file;
            remoteTime = modified;
        }

        @Override
        public boolean isConfigured() {
            return configured;
        }

        @Override
        public Optional<Path> fetchIfNewer(FileTime since) throws IOException {
            sinceValues.add(since);
            if (failuresLeft > 0) {
                failuresLeft--;
                throw new IOException("Fiserv SFTP server unavailable");
            }
            if (remoteFile == null || (since != null && remoteTime.compareTo(since) <= 0)) {
                return Optional.empty();
            }
            downloads++;
            Path saved = Files.copy(remoteFile, dir.resolve("download-" + downloads + ".txt"),
                    StandardCopyOption.REPLACE_EXISTING);
            Files.setLastModifiedTime(saved, remoteTime);
            return Optional.of(saved);
        }

        @Override
        public Path latestLocalFile() {
            return local;
        }
    }

    /** Records what the job schedules; one-shot retries are run by the test, not by a clock. */
    private static final class RecordingScheduler implements TaskScheduler {

        final List<Runnable> retries = new ArrayList<>();
        final List<Long> retryDelays = new ArrayList<>();
        final List<Duration> fixedRatePeriods = new ArrayList<>();
        final List<Long> fixedRateDelays = new ArrayList<>();

        void runNextRetry() {
            retries.remove(0).run();
        }

        private static long minutesFromNow(Instant startTime) {
            return Math.round(Duration.between(Instant.now(), startTime).toSeconds() / 60.0);
        }

        @Override
        public ScheduledFuture<?> schedule(Runnable task, Instant startTime) {
            retries.add(task);
            retryDelays.add(minutesFromNow(startTime));
            return null;
        }

        @Override
        public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, Instant startTime, Duration period) {
            fixedRatePeriods.add(period);
            fixedRateDelays.add(minutesFromNow(startTime));
            return null;
        }

        @Override
        public ScheduledFuture<?> schedule(Runnable task, Trigger trigger) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, Duration period) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ScheduledFuture<?> scheduleWithFixedDelay(Runnable task, Instant startTime, Duration delay) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ScheduledFuture<?> scheduleWithFixedDelay(Runnable task, Duration delay) {
            throw new UnsupportedOperationException();
        }
    }
}
