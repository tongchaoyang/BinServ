package chaoyang.tong.binservice.bin;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/** Holds the most recently loaded BIN file. A refresh swaps the whole file at once, so readers never see a partial one. */
public final class BinStore {

    /** The loaded records, the file's own date, when it was loaded, and which file it came from. */
    public record Snapshot(List<Bin> bins, LocalDate fileDate, Instant loadedAt, String source) {
    }

    private record State(Bins bins, Instant loadedAt, String source) {
    }

    private final AtomicReference<State> current = new AtomicReference<>(new State(Bins.empty(), null, null));

    /** Makes {@code file} the current BIN file. */
    public void replace(Bins file, String source) {
        current.set(new State(file, Instant.now(), source));
    }

    public Snapshot snapshot() {
        State state = current.get();
        return new Snapshot(state.bins().getBins(), state.bins().fileDate(), state.loadedAt(), state.source());
    }

    /** Finds the record for a card number or card prefix by binary search on {@code lowPrefix}. */
    public Optional<Bin> lookup(String cardNumber) {
        return current.get().bins().find(cardNumber);
    }
}
