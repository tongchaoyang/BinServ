package chaoyang.tong.binservice.bin;

import java.util.List;

/**
 * Field positions in a Fiserv BIN file line. Every line is 250 characters; the first character is
 * the record type:
 *
 * <pre>
 * H  header   H2022-03-13        file date at 1–10 (yyyy-MM-dd)
 * D  detail   one prefix or prefix range (fields below)
 * T  trailer  T000004999         record count at 1–9
 * </pre>
 *
 * <p>These positions were worked out from a sample file, not from a Fiserv specification. Fields
 * whose meaning isn't known yet are named after their start position ({@code field101}); they are
 * still kept in {@link Bin#fields()}. When Fiserv's record layout is available, rename them here.
 */
public final class BinRecordLayout {

    /** A field at {@code start} (0-based, inclusive) to {@code end} (exclusive). */
    public record Field(String name, int start, int end) {

        public String read(String line) {
            if (start >= line.length()) {
                return "";
            }
            return line.substring(start, Math.min(end, line.length())).trim();
        }
    }

    public static final char HEADER = 'H';
    public static final char DETAIL = 'D';
    public static final char TRAILER = 'T';

    public static final int LINE_LENGTH = 250;

    public static final Field FILE_DATE = new Field("fileDate", 1, 11);
    public static final Field RECORD_COUNT = new Field("recordCount", 1, 10);

    public static final Field LOW_PREFIX = new Field("lowPrefix", 1, 17);
    public static final Field HIGH_PREFIX = new Field("highPrefix", 17, 33);
    public static final Field PREFIX_LENGTH = new Field("prefixLength", 33, 35);
    public static final Field CARD_NUMBER_LENGTH = new Field("cardNumberLength", 35, 37);
    public static final Field BANK_NAME = new Field("bankName", 37, 97);
    public static final Field COUNTRY = new Field("country", 97, 100);
    public static final Field NETWORK_CODE = new Field("networkCode", 100, 101);
    public static final Field LAST_UPDATED = new Field("lastUpdated", 105, 111);
    public static final Field CARD_TYPE_CODE = new Field("cardTypeCode", 203, 205);
    public static final Field MIN_CARD_NUMBER_LENGTH = new Field("minCardNumberLength", 205, 207);
    public static final Field MAX_CARD_NUMBER_LENGTH = new Field("maxCardNumberLength", 207, 209);
    public static final Field CURRENCY_CODE = new Field("currencyCode", 212, 215);

    /** Every field of a detail record, in file order. Positions 102–104, 188–193 and 222–237 are always blank. */
    public static final List<Field> DETAIL_FIELDS = List.of(
            LOW_PREFIX,
            HIGH_PREFIX,
            PREFIX_LENGTH,
            CARD_NUMBER_LENGTH,
            BANK_NAME,
            COUNTRY,
            NETWORK_CODE,
            new Field("field101", 101, 102),   // second network/product letter: X, H, L, N, K, P, ...
            LAST_UPDATED,
            new Field("field111", 111, 113),   // two digits
            new Field("field113", 113, 173),   // 20 three-character codes, e.g. "P00 00 00 ..."
            new Field("field173", 173, 174),   // S or U
            new Field("field175", 175, 188),   // 12 Y/N flags
            new Field("field194", 194, 195),
            new Field("field195", 195, 196),
            new Field("field196", 196, 198),
            new Field("field198", 198, 199),
            new Field("field199", 199, 201),
            new Field("field201", 201, 202),
            new Field("field202", 202, 203),   // Y/N
            CARD_TYPE_CODE,
            MIN_CARD_NUMBER_LENGTH,
            MAX_CARD_NUMBER_LENGTH,
            new Field("field209", 209, 210),   // Y
            new Field("field210", 210, 212),   // 01 or 02
            CURRENCY_CODE,
            new Field("field215", 215, 222),
            new Field("field238", 238, 242),
            new Field("field242", 242, 250));

    private BinRecordLayout() {
    }
}
