package chaoyang.tong.binservice.web;

import java.time.Instant;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class PingController {

    private final String appName;

    public PingController(@Value("${spring.application.name}") String appName) {
        this.appName = appName;
    }

    @GetMapping("/ping")
    public Map<String, Object> ping() {
        return Map.of("service", appName, "status", "ok", "time", Instant.now().toString());
    }
}
