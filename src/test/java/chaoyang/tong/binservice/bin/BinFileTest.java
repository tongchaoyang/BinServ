package chaoyang.tong.binservice.bin;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import org.junit.jupiter.api.Test;

class BinFileTest {

    @Test
    void findsRangeByBinarySearchOnLowPrefix() {
        BinFile file = file(
                BIN.of("400000", "400099", "A"),
                BIN.of("400100", "400199", "B"),
                BIN.of("510000", "510999", "C"));

        assertThat(file.find("4000001234567890")).map(BIN::bankName).contains("A");
        assertThat(file.find("4000991234567890")).map(BIN::bankName).contains("A");
        assertThat(file.find("4001991234567890")).map(BIN::bankName).contains("B");
        assertThat(file.find("5105551234567890")).map(BIN::bankName).contains("C");
        assertThat(file.find("4002001234567890")).isEmpty();
        assertThat(file.find("3999991234567890")).isEmpty();
        assertThat(file.find("9999999999999999")).isEmpty();
    }

    @Test
    void comparesPrefixesAsTextRegardlessOfLength() {
        BinFile file = file(
                BIN.of("02150201", "02150201", "leading-zero"),
                BIN.of("222635", "222635", "six-digit"),
                BIN.of("401317000", "401317005", "nine-digit"),
                BIN.of("40133101", "40133109", "eight-digit"),
                BIN.of("401919000000", "401919000000", "twelve-digit"));

        assertThat(file.find("0215020112345678")).map(BIN::bankName).contains("leading-zero");
        assertThat(file.find("2226351234567890")).map(BIN::bankName).contains("six-digit");
        assertThat(file.find("4013170051234567")).map(BIN::bankName).contains("nine-digit");
        assertThat(file.find("4013310912345678")).map(BIN::bankName).contains("eight-digit");
        assertThat(file.find("4019190000001234")).map(BIN::bankName).contains("twelve-digit");
        assertThat(file.find("4013170061234567")).isEmpty();
        assertThat(file.find("4019190000011234")).isEmpty();
    }

    @Test
    void rejectsInvalidInput() {
        BinFile file = file(BIN.of("401919000000", "401919000000", "A"));

        assertThat(file.find("401919")).isEmpty();
        assertThat(file.find("4019x90000001234")).isEmpty();
        assertThat(file.find("")).isEmpty();
        assertThat(file.find(null)).isEmpty();
        assertThat(BinFile.empty().find("4111111111111111")).isEmpty();
    }

    @Test
    void agreesWithLinearScanOnSampleFile() throws Exception {
        BinFile file = new BinFileParser().parse(Path.of("src/test/resources/fiserv-bin-sample.txt"));
        List<BIN> bins = file.bins();
        Random random = new Random(7);

        List<String> cards = new ArrayList<>();
        for (BIN bin : bins) {
            cards.add(card(bin.lowPrefix(), random));
            cards.add(card(bin.highPrefix(), random));
        }
        for (int i = 0; i < 5_000; i++) {
            cards.add(card(String.valueOf(random.nextInt(10)), random));
        }

        for (String card : cards) {
            Optional<BIN> expected = bins.stream().filter(bin -> bin.matches(card)).findFirst();
            assertThat(file.find(card)).as(card).isEqualTo(expected);
        }
    }

    private static BinFile file(BIN... bins) {
        return new BinFile(null, List.of(bins), 0);
    }

    private static String card(String prefix, Random random) {
        StringBuilder card = new StringBuilder(prefix);
        while (card.length() < 16) {
            card.append(random.nextInt(10));
        }
        return card.toString();
    }
}
