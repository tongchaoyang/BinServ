package chaoyang.tong.binservice.bin;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Holds the most recently loaded BIN file. A refresh swaps the whole file at once, so readers never
 * see a partial one. {@code current} is {@code volatile} so request threads see a refresh made on the
 * refresh job's thread; {@link State} and everything in it is immutable.
 */
public final class BinStore {

    /** The loaded records, the file's own date, and which file it came from. */
    public record Snapshot(List<Bin> bins, LocalDate fileDate, String source) {
    }

    private record State(Bins bins, LocalDate fileDate, String source) {
    }

    private volatile State current = new State(Bins.empty(), null, null);

    /** Makes {@code file} the current BIN file. */
    public void replace(Bins bins, String source) {
        current = new State(bins, bins.fileDate(), source);
    }

    public Snapshot snapshot() {
        State state = current; // read once so all fields come from the same file
        return new Snapshot(state.bins().getBins(), state.fileDate(), state.source());
    }

    /** Finds the record for a card number or card prefix by binary search on {@code lowPrefix}. */
    public Optional<Bin> lookup(String cardNumber) {
        return current.bins().find(cardNumber);
    }
}
