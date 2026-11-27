package chaoyang.tong.binservice.bin;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * A parsed BIN file: its date, its detail records in file order, and binary search over them.
 *
 * <p>The records are sorted by {@code lowPrefix} as text, as in the Fiserv file. Prefixes and card
 * numbers are compared as plain strings, so a prefix sorts before every card number that starts with
 * it. {@link Arrays#binarySearch(Object[], Object)} gives the position of a card number among the low
 * prefixes; the record just before that position is the only one that can contain it, and
 * {@link BIN#matches(String)} checks that it does.
 */
public final class BinFile {

    private final LocalDate fileDate;
    private final List<BIN> bins;
    private final int skipped;
    private final String[] lowPrefixes;

    /**
     * @param fileDate date from the header record
     * @param bins     the detail records, sorted by {@code lowPrefix} as text; {@link BinFileParser}
     *                 rejects files that aren't
     * @param skipped  detail lines that couldn't be parsed and were left out
     */
    public BinFile(LocalDate fileDate, List<BIN> bins, int skipped) {
        this.fileDate = fileDate;
        this.bins = List.copyOf(bins);
        this.skipped = skipped;
        this.lowPrefixes = this.bins.stream().map(BIN::lowPrefix).toArray(String[]::new);
    }

    /** An empty file, before anything has been loaded. */
    public static BinFile empty() {
        return new BinFile(null, List.of(), 0);
    }

    /** Date from the header record. */
    public LocalDate fileDate() {
        return fileDate;
    }

    /** The detail records, in file order. */
    public List<BIN> bins() {
        return bins;
    }

    /** Detail lines that couldn't be parsed and were left out. */
    public int skipped() {
        return skipped;
    }

    /** The detail records as an array. */
    public BIN[] toArray() {
        return bins.toArray(BIN[]::new);
    }

    /** Finds the record for a card number. Returns empty for anything that isn't all digits. */
    public Optional<BIN> find(String cardNumber) {
        if (!BIN.isDigits(cardNumber)) {
            return Optional.empty();
        }
        int result = Arrays.binarySearch(lowPrefixes, cardNumber);
        // Exact hit, or the record before the insertion point: the last lowPrefix <= cardNumber.
        int candidate = result >= 0 ? result : -result - 2;
        if (candidate < 0) {
            return Optional.empty();
        }
        BIN bin = bins.get(candidate);
        return bin.matches(cardNumber) ? Optional.of(bin) : Optional.empty();
    }
}
