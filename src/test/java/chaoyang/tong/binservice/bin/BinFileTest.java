package chaoyang.tong.binservice.bin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import org.junit.jupiter.api.Test;

class BinFileTest {

    @Test
    void findsRangeByBinarySearchOnLowPrefix() {
        Bins file = file(
                Bin.of("400000", "400099", "A"),
                Bin.of("400100", "400199", "B"),
                Bin.of("510000", "510999", "C"));

        assertThat(file.find("4000001234567890")).map(Bin::bankName).contains("A");
        assertThat(file.find("4000991234567890")).map(Bin::bankName).contains("A");
        assertThat(file.find("4001991234567890")).map(Bin::bankName).contains("B");
        assertThat(file.find("5105551234567890")).map(Bin::bankName).contains("C");
        assertThat(file.find("4002001234567890")).isEmpty();
        assertThat(file.find("3999991234567890")).isEmpty();
        assertThat(file.find("9999999999999999")).isEmpty();
    }

    @Test
    void comparesPrefixesAsTextRegardlessOfLength() {
        Bins file = file(
                Bin.of("02150201", "02150201", "leading-zero"),
                Bin.of("222635", "222635", "six-digit"),
                Bin.of("401317000", "401317005", "nine-digit"),
                Bin.of("40133101", "40133109", "eight-digit"),
                Bin.of("401919000000", "401919000000", "twelve-digit"));

        assertThat(file.find("0215020112345678")).map(Bin::bankName).contains("leading-zero");
        assertThat(file.find("2226351234567890")).map(Bin::bankName).contains("six-digit");
        assertThat(file.find("4013170051234567")).map(Bin::bankName).contains("nine-digit");
        assertThat(file.find("4013310912345678")).map(Bin::bankName).contains("eight-digit");
        assertThat(file.find("4019190000001234")).map(Bin::bankName).contains("twelve-digit");
        assertThat(file.find("4013170061234567")).isEmpty();
        assertThat(file.find("4019190000011234")).isEmpty();
    }

    @Test
    void ordersBinsByLowPrefix() {
        List<Bin> bins = new ArrayList<>(List.of(
                Bin.of("510000", "510999", "C"),
                Bin.of("401919000000", "401919000000", "B"),
                Bin.of("02150201", "02150201", "A"),
                Bin.of("40133101", "40133109", "D")));
        Collections.sort(bins);

        assertThat(bins).extracting(Bin::lowPrefix)
                .containsExactly("02150201", "40133101", "401919000000", "510000");
        assertThat(Bin.of("400000", "400099", "A").compareTo(Bin.of("400000", "400999", "B"))).isZero();
    }

    @Test
    void binsListIsUnmodifiable() {
        Bins file = file(Bin.of("400000", "400099", "A"));

        assertThatThrownBy(() -> file.getBins().add(Bin.of("500000", "500099", "B")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsInvalidInput() {
        Bins file = file(Bin.of("401919000000", "401919000000", "A"));

        assertThat(file.find("401919")).isEmpty();
        assertThat(file.find("4019x90000001234")).isEmpty();
        assertThat(file.find("")).isEmpty();
        assertThat(file.find(null)).isEmpty();
        assertThat(Bins.empty().find("4111111111111111")).isEmpty();
    }

    @Test
    void agreesWithLinearScanOnSampleFile() throws Exception {
        Bins file = new BinFileParser().parse(Path.of("src/test/resources/fiserv-bin-sample.txt"));
        List<Bin> bins = file.getBins();
        Random random = new Random(7);

        List<String> cards = new ArrayList<>();
        for (Bin bin : bins) {
            cards.add(card(bin.lowPrefix(), random));
            cards.add(card(bin.highPrefix(), random));
        }
        for (int i = 0; i < 5_000; i++) {
            cards.add(card(String.valueOf(random.nextInt(10)), random));
        }

        for (String card : cards) {
            Optional<Bin> expected = bins.stream().filter(bin -> bin.matches(card)).findFirst();
            assertThat(file.find(card)).as(card).isEqualTo(expected);
        }
    }

    private static Bins file(Bin... bins) {
        return new Bins(null, List.of(bins), 0);
    }

    private static String card(String prefix, Random random) {
        StringBuilder card = new StringBuilder(prefix);
        while (card.length() < 16) {
            card.append(random.nextInt(10));
        }
        return card.toString();
    }
}
