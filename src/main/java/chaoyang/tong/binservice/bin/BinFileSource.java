package chaoyang.tong.binservice.bin;

import java.io.IOException;
import java.nio.file.Path;

/** Where the weekly BIN file comes from; {@link SftpBinFileSource} fetches it from Fiserv. */
public interface BinFileSource {

    /** Whether enough is configured to fetch the file; when false the refresh job skips the download. */
    boolean isConfigured();

    /** Fetches the latest file and returns where it was saved locally. */
    Path fetch() throws IOException, InterruptedException;

    /** The most recently fetched file still on disk, or {@code null}; used if a download fails at startup. */
    Path latestLocalFile() throws IOException;
}
