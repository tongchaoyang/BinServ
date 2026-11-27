package chaoyang.tong.binservice.bin;

import java.nio.file.Path;
import java.time.Clock;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties(BinProperties.class)
class BinConfiguration {

    @Bean
    BinFileParser binFileParser(BinProperties properties) {
        return new BinFileParser(properties.charset());
    }

    @Bean
    BinStore binStore() {
        return new BinStore();
    }

    @Bean
    BinFileSource binFileSource(BinProperties properties) {
        BinProperties.Sftp sftp = properties.sftp();
        SftpBinFileSource.Settings settings = new SftpBinFileSource.Settings(
                sftp.host(),
                sftp.port(),
                sftp.username(),
                path(sftp.privateKey()),
                sftp.privateKeyPassphrase(),
                sftp.password(),
                path(sftp.knownHosts()),
                sftp.remoteDirectory(),
                sftp.filePattern(),
                sftp.connectTimeout());
        return new SftpBinFileSource(settings, Path.of(properties.download().directory()), Clock.systemDefaultZone());
    }

    private static Path path(String value) {
        return value == null || value.isBlank() ? null : Path.of(value.trim());
    }
}
