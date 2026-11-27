package chaoyang.tong.binservice.bin;

import static chaoyang.tong.binservice.bin.BinRecordLayout.*;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parses the Fiserv BIN file, a fixed-width file of header, detail and trailer records laid out as
 * described in {@link BinRecordLayout}, into {@link BIN} objects.
 *
 * <p>The file is rejected if it has no header, no trailer, or a trailer count that differs from the
 * number of detail records: any of these means the download was cut short or the file was altered.
 * It is also rejected if the detail records are not sorted by low prefix as text, since lookups rely
 * on that order for binary search.
 * Detail lines whose prefixes aren't digits, or whose range is reversed, are skipped and counted in
 * {@link BinFile#skipped()}; they still count toward the trailer total.
 */
public final class BinFileParser {

    private static final System.Logger LOG = System.getLogger(BinFileParser.class.getName());
    private static final int MAX_LOGGED_SKIPS = 10;
    private static final DateTimeFormatter YYMMDD = DateTimeFormatter.ofPattern("uuMMdd");

    private final Charset charset;

    public BinFileParser() {
        this(StandardCharsets.UTF_8);
    }

    /** @param charset encoding of the file; malformed bytes become U+FFFD rather than failing the file */
    public BinFileParser(Charset charset) {
        this.charset = charset;
    }

    public BinFile parse(Path file) throws IOException {
        try (Reader reader = new InputStreamReader(Files.newInputStream(file), charset)) {
            return parse(reader);
        }
    }

    public BinFile parse(Reader reader) throws IOException {
        BufferedReader in = reader instanceof BufferedReader b ? b : new BufferedReader(reader);

        LocalDate fileDate = null;
        Long trailerCount = null;
        List<BIN> bins = new ArrayList<>();
        String previousLow = null;
        int skipped = 0;
        int lineNo = 0;
        String line;
        while ((line = in.readLine()) != null) {
            lineNo++;
            if (line.isBlank()) {
                continue;
            }
            if (trailerCount != null) {
                throw new BinFileFormatException("BIN file has data after the trailer record, at line " + lineNo);
            }
            char type = line.charAt(0);
            if (fileDate == null && type != HEADER) {
                throw new BinFileFormatException("BIN file does not start with a header record");
            }
            switch (type) {
                case HEADER -> {
                    if (fileDate != null) {
                        throw new BinFileFormatException("BIN file has a second header record at line " + lineNo);
                    }
                    fileDate = parseFileDate(line);
                }
                case DETAIL -> {
                    BIN bin = toBin(line);
                    if (bin != null) {
                        if (previousLow != null && bin.lowPrefix().compareTo(previousLow) < 0) {
                            throw new BinFileFormatException("BIN file is not sorted by low prefix at line "
                                    + lineNo + ": " + bin.lowPrefix() + " comes after " + previousLow);
                        }
                        previousLow = bin.lowPrefix();
                        bins.add(bin);
                    } else {
                        skipped++;
                        if (skipped <= MAX_LOGGED_SKIPS) {
                            LOG.log(System.Logger.Level.WARNING, "Skipping BIN file line {0}: {1}",
                                    String.valueOf(lineNo), line.stripTrailing());
                        }
                    }
                }
                case TRAILER -> trailerCount = parseRecordCount(line);
                default -> {
                    skipped++;
                    LOG.log(System.Logger.Level.WARNING, "Skipping BIN file line {0} with unknown record type ''{1}''",
                            String.valueOf(lineNo), String.valueOf(type));
                }
            }
        }

        if (fileDate == null) {
            throw new BinFileFormatException("BIN file is empty");
        }
        if (trailerCount == null) {
            throw new BinFileFormatException("BIN file has no trailer record; the file may be incomplete");
        }
        int details = bins.size() + skipped;
        if (trailerCount != details) {
            throw new BinFileFormatException("BIN file trailer says " + trailerCount
                    + " records but the file has " + details + "; the file may be incomplete or altered");
        }
        if (skipped > 0) {
            LOG.log(System.Logger.Level.WARNING, "Skipped {0} of {1} BIN file records",
                    String.valueOf(skipped), String.valueOf(details));
        }
        return new BinFile(fileDate, bins, skipped);
    }

    private static LocalDate parseFileDate(String line) throws BinFileFormatException {
        String value = FILE_DATE.read(line);
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new BinFileFormatException("BIN file header has an invalid date: '" + value + "'");
        }
    }

    private static long parseRecordCount(String line) throws BinFileFormatException {
        String value = RECORD_COUNT.read(line);
        if (!BIN.isDigits(value)) {
            throw new BinFileFormatException("BIN file trailer has an invalid record count: '" + value + "'");
        }
        return Long.parseLong(value);
    }

    private static BIN toBin(String line) {
        String low = LOW_PREFIX.read(line);
        String high = HIGH_PREFIX.read(line);
        if (high.isEmpty()) {
            high = low;
        }
        if (!BIN.isDigits(low) || !BIN.isDigits(high)) {
            return null;
        }
        if (low.compareTo(high) > 0) {
            return null;
        }

        Map<String, String> fields = new LinkedHashMap<>();
        for (Field field : DETAIL_FIELDS) {
            fields.put(field.name(), field.read(line));
        }
        Integer prefixLength = number(fields.get(PREFIX_LENGTH.name()));
        return new BIN(
                low,
                high,
                prefixLength == null ? 0 : prefixLength,
                number(fields.get(CARD_NUMBER_LENGTH.name())),
                number(fields.get(MAX_CARD_NUMBER_LENGTH.name())),
                blankToNull(fields.get(BANK_NAME.name())),
                blankToNull(fields.get(COUNTRY.name())),
                blankToNull(fields.get(NETWORK_CODE.name())),
                blankToNull(fields.get(CARD_TYPE_CODE.name())),
                blankToNull(fields.get(CURRENCY_CODE.name())),
                date(fields.get(LAST_UPDATED.name())),
                fields);
    }

    private static Integer number(String value) {
        return BIN.isDigits(value) ? Integer.valueOf(value) : null;
    }

    private static LocalDate date(String yymmdd) {
        if (yymmdd == null || yymmdd.length() != 6) {
            return null;
        }
        try {
            return LocalDate.parse(yymmdd, YYMMDD);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }
}
