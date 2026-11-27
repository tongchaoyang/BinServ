package chaoyang.tong.binservice.bin;

import java.nio.charset.Charset;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings under {@code bin.*} in application.yml. */
@ConfigurationProperties(prefix = "bin")
public record BinProperties(Download download, Sftp sftp, Schedule schedule, Charset charset) {

    public BinProperties {
        if (charset == null) {
            charset = Charset.forName("UTF-8");
        }
    }

    /** @param directory where downloaded files are kept */
    public record Download(String directory) {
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

    /**
     * @param cron      when to download, in Spring's 6-field cron format
     * @param zone      time zone for {@code cron}
     * @param onStartup also refresh when the service starts
     */
    public record Schedule(String cron, String zone, boolean onStartup) {
    }
}
