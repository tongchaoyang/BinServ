package chaoyang.tong.binservice.web;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import chaoyang.tong.binservice.bin.Bin;
import chaoyang.tong.binservice.bin.BinStore;

@RestController
@RequestMapping("/api/v1/bins")
public class BinController {

    /** Body of a card lookup. Spaces and dashes in the number are ignored. */
    public record CardLookupRequest(String cardNumber) {
    }

    private final BinStore store;

    public BinController(BinStore store) {
        this.store = store;
    }

    /**
     * Returns the BIN record for a credit or debit card number (12 to 19 digits). The number is sent
     * in the body rather than the URL so it doesn't end up in access logs; it is never logged or
     * returned.
     *
     * @return 200 with the BIN, 400 if the number isn't 12 to 19 digits, 404 if no range matches
     */
    @PostMapping("/lookup")
    public ResponseEntity<Bin> lookupCard(@RequestBody CardLookupRequest request) {
        String digits = request.cardNumber() == null ? "" : request.cardNumber().replaceAll("[\\s-]", "");
        if (!digits.matches("\\d{12,19}")) {
            return ResponseEntity.badRequest().build();
        }
        return store.lookup(digits).map(ResponseEntity::ok).orElse(ResponseEntity.notFound().build());
    }

    /** Looks up a card prefix (6 to 11 digits). For a full card number use {@code POST /lookup}. */
    @GetMapping("/{prefix}")
    public ResponseEntity<Bin> lookup(@PathVariable String prefix) {
        if (!prefix.matches("\\d{6,11}")) {
            return ResponseEntity.badRequest().build();
        }
        return store.lookup(prefix).map(ResponseEntity::ok).orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        BinStore.Snapshot snapshot = store.snapshot();
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("records", snapshot.bins().size());
        status.put("fileDate", snapshot.fileDate());
        status.put("loadedAt", snapshot.loadedAt());
        status.put("source", snapshot.source());
        return status;
    }
}
