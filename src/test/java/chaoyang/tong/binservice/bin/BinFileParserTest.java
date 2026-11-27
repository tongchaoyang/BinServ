package chaoyang.tong.binservice.bin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

class BinFileParserTest {

    private static final Path SAMPLE = Path.of("src/test/resources/fiserv-bin-sample.txt");

    private final BinFileParser parser = new BinFileParser();

    @Test
    void parsesSampleFile() throws IOException {
        BinFile file = parser.parse(SAMPLE);

        assertThat(file.fileDate()).isEqualTo(LocalDate.of(2022, 3, 13));
        assertThat(file.bins()).hasSize(120);
        assertThat(file.skipped()).isZero();
        assertThat(file.toArray()).hasSize(120);
    }

    @Test
    void readsAllFieldsOfARangeRecord() throws IOException {
        BIN bin = record("40133101");

        assertThat(bin.lowPrefix()).isEqualTo("40133101");
        assertThat(bin.highPrefix()).isEqualTo("40133109");
        assertThat(bin.prefixLength()).isEqualTo(8);
        assertThat(bin.cardNumberLength()).isEqualTo(16);
        assertThat(bin.bankName()).isEqualTo("NETWORK ONLY");
        assertThat(bin.country()).isEqualTo("USA");
        assertThat(bin.network()).isEqualTo(BIN.Network.NETWORK_ONLY);
        assertThat(bin.cardTypeCode()).isNull();
        assertThat(bin.fundingType()).isEqualTo(BIN.FundingType.UNKNOWN);
        assertThat(bin.lastUpdated()).isEqualTo(LocalDate.of(2021, 3, 29));
        assertThat(bin.fields())
                .hasSize(BinRecordLayout.DETAIL_FIELDS.size())
                .containsEntry("field113", "D36P05E02D00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00");
    }

    @Test
    void mapsNetworksAndCardTypes() throws IOException {
        List<BIN> bins = parser.parse(SAMPLE).bins();

        assertThat(countBy(bins, BIN::network)).isEqualTo(Map.of(
                BIN.Network.VISA, 35L, BIN.Network.MASTERCARD, 47L, BIN.Network.NETWORK_ONLY, 20L,
                BIN.Network.DISCOVER, 11L, BIN.Network.AMEX, 7L));
        assertThat(countBy(bins, BIN::fundingType)).isEqualTo(Map.of(
                BIN.FundingType.CREDIT, 47L, BIN.FundingType.DEBIT, 26L, BIN.FundingType.PREPAID, 22L,
                BIN.FundingType.UNKNOWN, 25L));
        assertThat(record("401317000").fundingType()).isEqualTo(BIN.FundingType.DEBIT);
        assertThat(record("222635").fundingType()).isEqualTo(BIN.FundingType.PREPAID);
    }

    @Test
    void readsOptionalFields() throws IOException {
        BIN mastercard = record("222635");
        assertThat(mastercard.bankName()).isEqualTo("METABANK, NATIONAL ASSOCIATION");
        assertThat(mastercard.currencyCode()).isEqualTo("840");

        BIN amex = record("340000");
        assertThat(amex.bankName()).isNull();
        assertThat(amex.country()).isNull();
        assertThat(amex.cardNumberLength()).isEqualTo(15);

        BIN discover = record("300000");
        assertThat(discover.highPrefix()).isEqualTo("305990");
        assertThat(discover.maxCardNumberLength()).isEqualTo(19);

        BIN twelveDigit = record("401919000000");
        assertThat(twelveDigit.prefixLength()).isEqualTo(12);
    }

    @Test
    void readsEveryPrefixLength() throws IOException {
        List<BIN> bins = parser.parse(SAMPLE).bins();

        assertThat(bins.stream().map(BIN::prefixLength).distinct().sorted().toList())
                .isEqualTo(List.of(4, 5, 6, 7, 8, 9, 10, 11, 12, 13));
        assertThat(bins.stream().allMatch(bin -> bin.prefixLength() == bin.lowPrefix().length())).isTrue();
        assertThat(bins.stream().filter(bin -> !bin.lowPrefix().equals(bin.highPrefix())).count()).isEqualTo(44L);
    }

    @Test
    void keepsReplacementCharactersInBankNames() throws IOException {
        assertThat(record("401969").bankName()).startsWith("Federaci\uFFFDn de Cajas");
    }

    @Test
    void keepsLeadingZeros() throws IOException {
        assertThat(parser.parse(SAMPLE).bins().get(0).lowPrefix()).isEqualTo("02150201");
    }

    @Test
    void skipsDetailLinesWithInvalidPrefixes() throws IOException {
        BinFile file = parse(
                header("2026-11-30"),
                detail("400000", "400099", "Good Bank"),
                detail("40ABCD", "400099", "Not digits"),
                detail("400099", "400000", "Reversed"),
                trailer(3));

        assertThat(file.bins()).extracting(BIN::bankName).containsExactly("Good Bank");
        assertThat(file.skipped()).isEqualTo(2);
    }

    @Test
    void treatsBlankHighPrefixAsSinglePrefix() throws IOException {
        BinFile file = parse(header("2026-11-30"), detail("400000", "", "Bank"), trailer(1));

        assertThat(file.bins()).singleElement()
                .satisfies(bin -> assertThat(bin.highPrefix()).isEqualTo("400000"));
    }

    @Test
    void rejectsTrailerCountMismatch() {
        assertThatThrownBy(() -> parse(header("2026-11-30"), detail("400000", "400099", "Bank"), trailer(2)))
                .isInstanceOf(BinFileFormatException.class)
                .hasMessageContaining("trailer says 2 records but the file has 1");
    }

    @Test
    void keepsFileOrderSortedByLowPrefixAsText() throws IOException {
        List<String> lows = parser.parse(SAMPLE).bins().stream().map(BIN::lowPrefix).toList();

        assertThat(lows).isEqualTo(lows.stream().sorted().toList());
        assertThat(lows.get(0)).isEqualTo("02150201");
        assertThat(lows.get(lows.size() - 1)).isEqualTo("4026958999999");
    }

    @Test
    void rejectsFileNotSortedByLowPrefix() {
        assertThatThrownBy(() -> parse(
                header("2026-11-30"),
                detail("510000", "510099", "Second"),
                detail("400000", "400099", "First"),
                trailer(2)))
                .isInstanceOf(BinFileFormatException.class)
                .hasMessageContaining("not sorted by low prefix");
    }

    @Test
    void rejectsFileWithoutTrailer() {
        assertThatThrownBy(() -> parse(header("2026-11-30"), detail("400000", "400099", "Bank")))
                .isInstanceOf(BinFileFormatException.class)
                .hasMessageContaining("no trailer");
    }

    @Test
    void rejectsFileWithoutHeader() {
        assertThatThrownBy(() -> parse(detail("400000", "400099", "Bank"), trailer(1)))
                .isInstanceOf(BinFileFormatException.class)
                .hasMessageContaining("header");
    }

    @Test
    void rejectsInvalidHeaderDate() {
        assertThatThrownBy(() -> parse(header("2026-13-45"), trailer(0)))
                .isInstanceOf(BinFileFormatException.class)
                .hasMessageContaining("invalid date");
    }

    @Test
    void rejectsDataAfterTrailer() {
        assertThatThrownBy(() -> parse(header("2026-11-30"), trailer(0), detail("400000", "400099", "Bank")))
                .isInstanceOf(BinFileFormatException.class)
                .hasMessageContaining("after the trailer");
    }

    @Test
    void rejectsEmptyFile() {
        assertThatThrownBy(() -> parser.parse(new StringReader("\n\n")))
                .isInstanceOf(BinFileFormatException.class)
                .hasMessageContaining("empty");
    }

    private BIN record(String lowPrefix) throws IOException {
        return parser.parse(SAMPLE).bins().stream()
                .filter(bin -> bin.lowPrefix().equals(lowPrefix))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No record with lowPrefix " + lowPrefix));
    }

    private static <K> Map<K, Long> countBy(List<BIN> bins, Function<BIN, K> key) {
        return bins.stream().collect(Collectors.groupingBy(key, Collectors.counting()));
    }

    private BinFile parse(String... lines) throws IOException {
        return parser.parse(new StringReader(String.join("\n", lines) + "\n"));
    }

    private static String header(String date) {
        return pad("H" + date);
    }

    private static String trailer(int count) {
        return pad("T" + String.format("%09d", count));
    }

    private static String detail(String low, String high, String bank) {
        StringBuilder line = new StringBuilder(pad("D"));
        put(line, BinRecordLayout.LOW_PREFIX, low);
        put(line, BinRecordLayout.HIGH_PREFIX, high);
        put(line, BinRecordLayout.PREFIX_LENGTH, String.format("%02d", low.length()));
        put(line, BinRecordLayout.CARD_NUMBER_LENGTH, "16");
        put(line, BinRecordLayout.BANK_NAME, bank);
        put(line, BinRecordLayout.COUNTRY, "USA");
        put(line, BinRecordLayout.NETWORK_CODE, "V");
        put(line, BinRecordLayout.LAST_UPDATED, "261130");
        put(line, BinRecordLayout.CARD_TYPE_CODE, "CC");
        return line.toString();
    }

    private static void put(StringBuilder line, BinRecordLayout.Field field, String value) {
        line.replace(field.start(), field.start() + value.length(), value);
    }

    private static String pad(String s) {
        return s + " ".repeat(BinRecordLayout.LINE_LENGTH - s.length());
    }
}
