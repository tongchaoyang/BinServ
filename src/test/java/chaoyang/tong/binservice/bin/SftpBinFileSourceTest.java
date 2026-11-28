package chaoyang.tong.binservice.bin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;

import org.apache.sshd.common.config.keys.PublicKeyEntry;
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.apache.sshd.sftp.server.SftpSubsystemFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs against an embedded SFTP server. */
class SftpBinFileSourceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-30T14:00:00Z"), ZoneOffset.UTC);
    private static final String OLDER = "H2026-11-23\nD400000          400099          0616Older Bank\nT000000001\n";
    private static final String NEWER = "H2026-11-30\nD400000          400099          0616Newer Bank\nT000000001\n";

    @TempDir
    Path tmp;

    private SshServer server;
    private Path outbound;
    private Path localDir;
    private Path knownHosts;
    private KeyPair clientKey;

    @BeforeEach
    void startServer() throws Exception {
        Path remoteRoot = Files.createDirectories(tmp.resolve("remote"));
        outbound = Files.createDirectories(remoteRoot.resolve("outbound"));
        localDir = tmp.resolve("local");

        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        clientKey = generator.generateKeyPair();

        SimpleGeneratorHostKeyProvider hostKeys = new SimpleGeneratorHostKeyProvider(tmp.resolve("hostkey.ser"));
        server = SshServer.setUpDefaultServer();
        server.setHost("127.0.0.1");
        server.setPort(0);
        server.setKeyPairProvider(hostKeys);
        server.setPasswordAuthenticator((user, password, session) -> "fiserv".equals(user) && "secret".equals(password));
        server.setPublickeyAuthenticator((user, key, session) -> "fiserv".equals(user) && key.equals(clientKey.getPublic()));
        server.setSubsystemFactories(List.of(new SftpSubsystemFactory()));
        server.setFileSystemFactory(new VirtualFileSystemFactory(remoteRoot));
        server.start();

        PublicKey hostKey = hostKeys.loadKeys(null).iterator().next().getPublic();
        knownHosts = writeKnownHosts(hostKey);
    }

    @AfterEach
    void stopServer() throws IOException {
        server.stop(true);
    }

    @Test
    void downloadsNewestMatchingFile() throws Exception {
        remoteFile("BIN_20261123.txt", OLDER, "2026-11-23T10:00:00Z");
        remoteFile("BIN_20261130.txt", NEWER, "2026-11-30T10:00:00Z");
        remoteFile("README.csv", "not a BIN file", "2026-11-30T12:00:00Z");

        SftpBinFileSource source = source("secret", "BIN_*.txt");
        Path file = source.fetchIfNewer(null).orElseThrow();

        assertThat(file).isEqualTo(localDir.resolve("bin-2026-11-30.txt"));
        assertThat(Files.readString(file)).isEqualTo(NEWER);
        assertThat(source.latestLocalFile()).isEqualTo(file);
        assertThat(new BinFileParser().parse(file).getBins())
                .singleElement()
                .satisfies(bin -> assertThat(bin.bankName()).isEqualTo("Newer Bank"));
    }

    @Test
    void keepsServerModificationTime() throws Exception {
        remoteFile("BIN_20261130.txt", NEWER, "2026-11-30T10:00:00Z");

        Path file = source("secret", "BIN_*.txt").fetchIfNewer(null).orElseThrow();

        assertThat(Files.getLastModifiedTime(file)).isEqualTo(FileTime.from(Instant.parse("2026-11-30T10:00:00Z")));
    }

    @Test
    void downloadsOnlyWhenServerHasNewerFile() throws Exception {
        remoteFile("BIN_20261123.txt", OLDER, "2026-11-23T10:00:00Z");
        SftpBinFileSource source = source("secret", "BIN_*.txt");
        FileTime loaded = Files.getLastModifiedTime(source.fetchIfNewer(null).orElseThrow());

        assertThat(source.fetchIfNewer(loaded)).isEmpty();

        remoteFile("BIN_20261130.txt", NEWER, "2026-11-30T10:00:00Z");
        Path file = source.fetchIfNewer(loaded).orElseThrow();
        assertThat(Files.readString(file)).isEqualTo(NEWER);
    }

    @Test
    void logsInWithPrivateKey() throws Exception {
        remoteFile("BIN_20261130.txt", NEWER, "2026-11-30T10:00:00Z");
        Path keyFile = tmp.resolve("id_rsa");
        Files.writeString(keyFile, "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(clientKey.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n");

        SftpBinFileSource.Settings settings = new SftpBinFileSource.Settings(
                "127.0.0.1", server.getPort(), "fiserv", keyFile, null, null, knownHosts,
                "/outbound/", "BIN_*.txt", Duration.ofSeconds(10));
        Path file = new SftpBinFileSource(settings, localDir, CLOCK).fetchIfNewer(null).orElseThrow();

        assertThat(Files.readString(file)).isEqualTo(NEWER);
    }

    @Test
    void rejectsUnknownHostKey() throws Exception {
        remoteFile("BIN_20261130.txt", NEWER, "2026-11-30T10:00:00Z");
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        knownHosts = writeKnownHosts(generator.generateKeyPair().getPublic());

        assertThatThrownBy(() -> source("secret", "BIN_*.txt").fetchIfNewer(null)).isInstanceOf(IOException.class);
        assertThat(localFiles()).isEmpty();
    }

    @Test
    void rejectsWrongPassword() {
        remoteFile("BIN_20261130.txt", NEWER, "2026-11-30T10:00:00Z");

        assertThatThrownBy(() -> source("wrong", "BIN_*.txt").fetchIfNewer(null)).isInstanceOf(IOException.class);
    }

    @Test
    void failsWhenNoFileMatches() throws IOException {
        remoteFile("README.csv", "not a BIN file", "2026-11-30T12:00:00Z");

        assertThatThrownBy(() -> source("secret", "BIN_*.txt").fetchIfNewer(null))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("No file matching 'BIN_*.txt'");
        assertThat(localFiles()).isEmpty();
    }

    @Test
    void failsWithoutKnownHostsFile() {
        knownHosts = tmp.resolve("missing_known_hosts");

        assertThatThrownBy(() -> source("secret", "BIN_*.txt").fetchIfNewer(null))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("known_hosts file not found");
    }

    @Test
    void isUnconfiguredWithoutHost() {
        SftpBinFileSource source = new SftpBinFileSource(
                new SftpBinFileSource.Settings("", 22, null, null, null, null, null, null, null, Duration.ofSeconds(1)),
                localDir, CLOCK);
        assertThat(source.isConfigured()).isFalse();
    }

    private SftpBinFileSource source(String password, String pattern) {
        SftpBinFileSource.Settings settings = new SftpBinFileSource.Settings(
                "127.0.0.1", server.getPort(), "fiserv", null, null, password, knownHosts,
                "/outbound", pattern, Duration.ofSeconds(10));
        return new SftpBinFileSource(settings, localDir, CLOCK);
    }

    private void remoteFile(String name, String content, String modified) {
        try {
            Path file = Files.writeString(outbound.resolve(name), content);
            Files.setLastModifiedTime(file, FileTime.from(Instant.parse(modified)));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private Path writeKnownHosts(PublicKey hostKey) throws IOException {
        String line = "[127.0.0.1]:" + server.getPort() + " " + PublicKeyEntry.toString(hostKey) + "\n";
        return Files.writeString(tmp.resolve("known_hosts"), line);
    }

    private List<Path> localFiles() throws IOException {
        if (!Files.isDirectory(localDir)) {
            return List.of();
        }
        try (var files = Files.list(localDir)) {
            return files.toList();
        }
    }
}
