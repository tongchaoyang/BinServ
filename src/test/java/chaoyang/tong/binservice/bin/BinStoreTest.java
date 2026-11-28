package chaoyang.tong.binservice.bin;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

class BinStoreTest {

    @Test
    void matchesCardNumbersInsideRange() {
        Bin range = Bin.of("400000", "400099", "A");
        assertThat(range.matches("4000001234567890")).isTrue();
        assertThat(range.matches("4000991234567890")).isTrue();
        assertThat(range.matches("4001001234567890")).isFalse();
        assertThat(range.matches("40000")).isFalse();
        assertThat(range.matches("40000x1234")).isFalse();
    }

    @Test
    void comparesPrefixesOfDifferentLengths() {
        Bin range = Bin.of("4", "49", "A");
        assertThat(range.matches("4999")).isTrue();
        assertThat(range.matches("4000")).isTrue();
        assertThat(range.matches("5000")).isFalse();
    }

    @Test
    void replacesListAndLooksUp() {
        BinStore store = new BinStore();
        store.replace(new Bins(LocalDate.of(2026, 11, 30), List.of(
                Bin.of("400000", "400099", "A"),
                Bin.of("41000012", "41000012", "B"),
                Bin.of("510000", "510999", "C")), 0), "test.txt");

        assertThat(store.lookup("4000501234567890")).map(Bin::bankName).contains("A");
        assertThat(store.lookup("4100001299999999")).map(Bin::bankName).contains("B");
        assertThat(store.lookup("5105551234567890")).map(Bin::bankName).contains("C");
        assertThat(store.lookup("5100000000000000")).map(Bin::bankName).contains("C");
        assertThat(store.lookup("4500000000000000")).isEmpty();
        assertThat(store.snapshot().bins()).hasSize(3);
        assertThat(store.snapshot().source()).isEqualTo("test.txt");
        assertThat(store.snapshot().fileDate()).isEqualTo(LocalDate.of(2026, 11, 30));
    }

    @Test
    void looksUpSampleFileRecords() throws Exception {
        BinStore store = new BinStore();
        store.replace(new BinFileParser().parse(Path.of("src/test/resources/fiserv-bin-sample.txt")), "sample");

        assertThat(store.lookup("4013310512345678")).map(Bin::lowPrefix).contains("40133101");
        assertThat(store.lookup("4019190000001234")).map(Bin::bankName).contains("United Bank for Africa Ghana Limited");
        assertThat(store.lookup("340012123456789")).map(Bin::network).contains(Bin.Network.AMEX);
        assertThat(store.lookup("5999999999999999")).isEmpty();
    }
}
