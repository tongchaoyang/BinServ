package chaoyang.tong.binservice.bin;

import java.nio.charset.Charset;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings under {@code bin.*} in application.yml. */
@ConfigurationProperties(prefix = "bin")
public record BinProperties(Download download, Sftp sftp, Charset charset) {

    public BinProperties {
        if (charset == null) {
            charset = Charset.forName("UTF-8");
        }
    }

    /**
     * @param directory         where downloaded files are kept
     * @param checkInterval     how often to check Fiserv for a newer file, counted from startup
     * @param retryInitialDelay first wait before retrying a failed download at startup, when there is
     *                          no local file; each later wait is twice as long
     * @param retryMaxDelay     longest wait between those retries
     */
    public record Download(String directory, Duration checkInterval, Duration retryInitialDelay,
            Duration retryMaxDelay) {

        public Download {
            if (checkInterval == null) {
                checkInterval = Duration.ofDays(7);
            }
            if (retryInitialDelay == null) {
                retryInitialDelay = Duration.ofMinutes(1);
            }
            if (retryMaxDelay == null) {
                retryMaxDelay = Duration.ofHours(1);
            }
        }
    }

    /**
     * Fiserv SFTP server.
     *
     * @param host                 blank disables downloading
     * @param privateKey           path to the private key file, if key authentication is used
     * @param privateKeyPassphrase passphrase for the private key, if it has one
     * @param password             password, if password authentication is used
     * @param knownHosts           known_hosts file that must contain the server's host key
     * @param remoteDirectory      directory holding the BIN files
     * @param filePattern          glob for the BIN file names; the newest match is downloaded
     * @param connectTimeout       timeout for connecting and logging in
     */
    public record Sftp(
            String host,
            int port,
            String username,
            String privateKey,
            String privateKeyPassphrase,
            String password,
            String knownHosts,
            String remoteDirectory,
            String filePattern,
            Duration connectTimeout) {
    }
}
