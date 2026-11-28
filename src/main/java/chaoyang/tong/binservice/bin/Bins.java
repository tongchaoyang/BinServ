package chaoyang.tong.binservice.bin;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * A parsed BIN file: its date, its detail records in file order, and binary search over them.
 *
 * <p>The records are sorted by {@code lowPrefix} as text, as in the Fiserv file, which is also the
 * natural order of {@link Bin}. Prefixes and card numbers are compared as plain strings, so a prefix
 * sorts before every card number that starts with it. {@link Collections#binarySearch(List, Object)}
 * gives the position of a card number among the records; the record just before that position is
 * the only one that can contain it, and {@link Bin#matches(String)} checks that it does.
 */
public final class Bins {

    private final LocalDate fileDate;
    private final List<Bin> bins;
    private final int skipped;

    /**
     * @param fileDate date from the header record
     * @param bins     the detail records, sorted by {@code lowPrefix} as text; {@link BinFileParser}
     *                 rejects files that aren't
     * @param skipped  detail lines that couldn't be parsed and were left out
     */
    public Bins(LocalDate fileDate, List<Bin> bins, int skipped) {
        this.fileDate = fileDate;
        this.bins = Collections.unmodifiableList(new ArrayList<>(bins));
        this.skipped = skipped;
    }

    /** An empty file, before anything has been loaded. */
    public static Bins empty() {
        return new Bins(null, List.of(), 0);
    }

    /** Date from the header record. */
    public LocalDate fileDate() {
        return fileDate;
    }

    /** The detail records, in file order. The list is unmodifiable. */
    public List<Bin> getBins() {
        return bins;
    }

    /** Detail lines that couldn't be parsed and were left out. */
    public int skipped() {
        return skipped;
    }

    /** Finds the record for a card number. Returns empty for anything that isn't all digits. */
    public Optional<Bin> find(String cardNumber) {
        if (!Bin.isDigits(cardNumber)) {
            return Optional.empty();
        }
        int result = Collections.binarySearch(bins, Bin.of(cardNumber, cardNumber, null));
        // Exact hit, or the record before the insertion point: the last lowPrefix <= cardNumber.
        int candidate = result >= 0 ? result : -result - 2;
        if (candidate < 0) {
            return Optional.empty();
        }
        Bin bin = bins.get(candidate);
        return bin.matches(cardNumber) ? Optional.of(bin) : Optional.empty();
    }
}
