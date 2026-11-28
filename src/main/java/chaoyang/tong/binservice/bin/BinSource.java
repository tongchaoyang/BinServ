package chaoyang.tong.binservice.bin;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Optional;

/** Where the BIN file comes from; {@link SftpBinFileSource} fetches it from Fiserv. */
public interface BinSource {

    /** Whether enough is configured to download the file; when false no download is attempted. */
    boolean isConfigured();

    /**
     * Downloads the newest file on the server if it was modified after {@code since}.
     * The saved file's last-modified time is set to the server's, so a later call can pass it back
     * as {@code since} to download only files that are newer still.
     *
     * @param since last-modified time of the file in use, or {@code null} to download regardless
     * @return the saved file, or empty if the server has nothing newer than {@code since}
     */
    Optional<Path> fetchIfNewer(FileTime since) throws IOException, InterruptedException;

    /** The most recently downloaded file still on disk, or {@code null} if there is none. */
    Path latestLocalFile() throws IOException;
}
