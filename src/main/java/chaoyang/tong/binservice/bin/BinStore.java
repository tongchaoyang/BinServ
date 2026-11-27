package chaoyang.tong.binservice.bin;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/** Holds the most recently loaded BIN file. A refresh swaps the whole file at once, so readers never see a partial one. */
public final class BinStore {

    /** The loaded records, the file's own date, when it was loaded, and which file it came from. */
    public record Snapshot(List<BIN> bins, LocalDate fileDate, Instant loadedAt, String source) {
    }

    private record State(BinFile file, Instant loadedAt, String source) {
    }

    private final AtomicReference<State> current = new AtomicReference<>(new State(BinFile.empty(), null, null));

    /** Makes {@code file} the current BIN file. */
    public void replace(BinFile file, String source) {
        current.set(new State(file, Instant.now(), source));
    }

    public Snapshot snapshot() {
        State state = current.get();
        return new Snapshot(state.file().bins(), state.file().fileDate(), state.loadedAt(), state.source());
    }

    /** The BIN array from the latest file. */
    public BIN[] toArray() {
        return current.get().file().toArray();
    }

    /** Finds the record for a card number or card prefix by binary search on {@code lowPrefix}. */
    public Optional<BIN> lookup(String cardNumber) {
        return current.get().file().find(cardNumber);
    }
}
