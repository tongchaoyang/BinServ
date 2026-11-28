package chaoyang.tong.binservice.bin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import org.apache.sshd.client.SshClient;
import org.apache.sshd.client.keyverifier.KnownHostsServerKeyVerifier;
import org.apache.sshd.client.keyverifier.RejectAllServerKeyVerifier;
import org.apache.sshd.client.session.ClientSession;
import org.apache.sshd.common.NamedResource;
import org.apache.sshd.common.config.keys.FilePasswordProvider;
import org.apache.sshd.common.keyprovider.KeyIdentityProvider;
import org.apache.sshd.common.util.security.SecurityUtils;
import org.apache.sshd.sftp.client.SftpClient;
import org.apache.sshd.sftp.client.SftpClientFactory;

/**
 * Downloads the BIN file from Fiserv's SFTP server.
 *
 * <p>It lists {@code remoteDirectory} and picks the most recently modified regular file whose name
 * matches {@code filePattern} (a glob such as {@code BIN_*.txt}). If that file is newer than the one
 * in use, it is saved locally as {@code bin-YYYY-MM-DD.txt} with the server's last-modified time.
 * The file is written to a temporary name and only moved into place once its size matches the
 * remote size, so a broken transfer never replaces the last good file.
 *
 * <p>The server's host key must be listed in {@code knownHosts}; unknown or changed keys are
 * rejected. Authentication uses the configured private key (RSA, ECDSA or Ed25519), a password, or
 * both; keys in the service user's {@code ~/.ssh} are not used.
 */
public final class SftpBinFileSource implements BinSource {

    static final String FILE_PREFIX = "bin-";
    static final String FILE_SUFFIX = ".txt";

    /**
     * @param host                 SFTP host; blank leaves the source unconfigured
     * @param privateKey           OpenSSH or PEM private key file, or {@code null}
     * @param privateKeyPassphrase passphrase for {@code privateKey}, or {@code null}
     * @param password             password, or {@code null}
     * @param knownHosts           known_hosts file holding the server's host key
     * @param remoteDirectory      directory to look in; blank means the login directory
     * @param filePattern          glob matched against file names; blank matches every file
     */
    public record Settings(
            String host,
            int port,
            String username,
            Path privateKey,
            String privateKeyPassphrase,
            String password,
            Path knownHosts,
            String remoteDirectory,
            String filePattern,
            Duration connectTimeout) {
    }

    private final Settings settings;
    private final Path directory;
    private final Clock clock;

    public SftpBinFileSource(Settings settings, Path directory, Clock clock) {
        this.settings = settings;
        this.directory = directory;
        this.clock = clock;
    }

    @Override
    public boolean isConfigured() {
        return !isBlank(settings.host());
    }

    @Override
    public Optional<Path> fetchIfNewer(FileTime since) throws IOException {
        if (!isConfigured()) {
            throw new IllegalStateException("SFTP host is not configured (bin.sftp.host)");
        }
        if (settings.knownHosts() == null || !Files.isReadable(settings.knownHosts())) {
            throw new IOException("known_hosts file not found: " + settings.knownHosts()
                    + "; add the Fiserv server's host key to it (bin.sftp.known-hosts)");
        }
        Files.createDirectories(directory);

        SshClient client = SshClient.setUpDefaultClient();
        // Use only the configured key, never the keys in the service user's ~/.ssh.
        client.setKeyIdentityProvider(KeyIdentityProvider.EMPTY_KEYS_PROVIDER);
        client.setServerKeyVerifier(
                new KnownHostsServerKeyVerifier(RejectAllServerKeyVerifier.INSTANCE, settings.knownHosts()));
        client.start();
        try (ClientSession session = connect(client)) {
            try (SftpClient sftp = SftpClientFactory.instance().createSftpClient(session)) {
                SftpClient.DirEntry latest = findLatest(sftp);
                FileTime modified = modifyTime(latest);
                if (since != null && modified.compareTo(since) <= 0) {
                    return Optional.empty();
                }
                Path file = download(sftp, remotePath(latest.getFilename()), latest.getAttributes().getSize());
                Files.setLastModifiedTime(file, modified);
                return Optional.of(file);
            }
        } finally {
            client.stop();
        }
    }

    private ClientSession connect(SshClient client) throws IOException {
        long timeoutMillis = settings.connectTimeout().toMillis();
        ClientSession session = client.connect(settings.username(), settings.host(), settings.port())
                .verify(timeoutMillis)
                .getSession();
        try {
            if (settings.privateKey() != null) {
                for (KeyPair key : loadKeys(session)) {
                    session.addPublicKeyIdentity(key);
                }
            }
            if (!isBlank(settings.password())) {
                session.addPasswordIdentity(settings.password());
            }
            session.auth().verify(timeoutMillis);
            return session;
        } catch (IOException | RuntimeException e) {
            session.close(true);
            throw e;
        }
    }

    private Iterable<KeyPair> loadKeys(ClientSession session) throws IOException {
        Path keyFile = settings.privateKey();
        FilePasswordProvider passphrase = isBlank(settings.privateKeyPassphrase())
                ? FilePasswordProvider.EMPTY
                : FilePasswordProvider.of(settings.privateKeyPassphrase());
        try (InputStream in = Files.newInputStream(keyFile)) {
            Iterable<KeyPair> keys = SecurityUtils.loadKeyPairIdentities(
                    session, NamedResource.ofName(keyFile.toString()), in, passphrase);
            if (keys == null || !keys.iterator().hasNext()) {
                throw new IOException("No key found in " + keyFile);
            }
            return keys;
        } catch (GeneralSecurityException e) {
            throw new IOException("Could not load private key " + keyFile, e);
        }
    }

    private SftpClient.DirEntry findLatest(SftpClient sftp) throws IOException {
        String dir = isBlank(settings.remoteDirectory()) ? "." : settings.remoteDirectory();
        PathMatcher matcher = isBlank(settings.filePattern())
                ? path -> true
                : FileSystems.getDefault().getPathMatcher("glob:" + settings.filePattern());
        Stream<SftpClient.DirEntry> entries = StreamSupport.stream(sftp.readDir(dir).spliterator(), false);
        return entries
                .filter(e -> e.getAttributes().isRegularFile())
                .filter(e -> matcher.matches(Path.of(e.getFilename())))
                .max(Comparator
                        .comparing((SftpClient.DirEntry e) -> modifyTime(e))
                        .thenComparing(SftpClient.DirEntry::getFilename))
                .orElseThrow(() -> new IOException("No file matching '" + settings.filePattern()
                        + "' in remote directory " + dir + " on " + settings.host()));
    }

    private static FileTime modifyTime(SftpClient.DirEntry entry) {
        return Objects.requireNonNullElse(entry.getAttributes().getModifyTime(), FileTime.fromMillis(0));
    }

    private Path download(SftpClient sftp, String remotePath, long remoteSize) throws IOException {
        Path partial = Files.createTempFile(directory, FILE_PREFIX, ".part");
        try {
            try (InputStream in = sftp.read(remotePath)) {
                Files.copy(in, partial, StandardCopyOption.REPLACE_EXISTING);
            }
            long localSize = Files.size(partial);
            if (remoteSize > 0 && localSize != remoteSize) {
                throw new IOException("Incomplete download of " + remotePath + ": got " + localSize
                        + " of " + remoteSize + " bytes");
            }
            if (localSize == 0) {
                throw new IOException("Remote BIN file is empty: " + remotePath);
            }
            Path target = directory.resolve(FILE_PREFIX + LocalDate.now(clock) + FILE_SUFFIX);
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return target;
        } finally {
            Files.deleteIfExists(partial);
        }
    }

    private String remotePath(String fileName) {
        String dir = settings.remoteDirectory();
        if (isBlank(dir)) {
            return fileName;
        }
        return dir.endsWith("/") ? dir + fileName : dir + "/" + fileName;
    }

    @Override
    public Path latestLocalFile() throws IOException {
        if (!Files.isDirectory(directory)) {
            return null;
        }
        // bin-YYYY-MM-DD.txt sorts chronologically by name.
        try (Stream<Path> files = Files.list(directory)) {
            return files
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return name.startsWith(FILE_PREFIX) && name.endsWith(FILE_SUFFIX);
                    })
                    .max(Comparator.comparing(p -> p.getFileName().toString()))
                    .orElse(null);
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
