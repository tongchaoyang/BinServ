package chaoyang.tong.binservice.bin;

import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One detail ({@code D}) record of the Fiserv BIN file: a card-number prefix, or a range of prefixes,
 * allocated to a bank.
 *
 * <p>Prefixes are strings so leading zeros and their length are kept; a single prefix has
 * {@code lowPrefix == highPrefix}. {@code fields} holds every field of the record by name, including
 * those not yet mapped to a property, so nothing in the line is lost. See {@link BinRecordLayout}.
 *
 * @param lowPrefix           first prefix of the range
 * @param highPrefix          last prefix of the range
 * @param prefixLength        number of digits in the prefix
 * @param cardNumberLength    card number length
 * @param maxCardNumberLength longest card number length for the range (e.g. 19 when 16–19 are issued)
 * @param bankName            issuing bank, as truncated to 60 characters in the file
 * @param country             ISO 3166 alpha-3 country code of the issuer
 * @param networkCode         one-letter card network code; see {@link #network()}
 * @param cardTypeCode        two-letter card type code, e.g. {@code CC} or {@code DC}; see {@link #fundingType()}
 * @param currencyCode        ISO 4217 numeric currency code, when given
 * @param lastUpdated         date the record was last changed
 * @param fields              every field of the record, trimmed, in file order
 */
public record BIN(
        String lowPrefix,
        String highPrefix,
        int prefixLength,
        Integer cardNumberLength,
        Integer maxCardNumberLength,
        String bankName,
        String country,
        String networkCode,
        String cardTypeCode,
        String currencyCode,
        LocalDate lastUpdated,
        Map<String, String> fields) {

    public enum Network { VISA, MASTERCARD, DISCOVER, AMEX, NETWORK_ONLY, UNKNOWN }

    public enum FundingType { CREDIT, DEBIT, PREPAID, UNKNOWN }

    public BIN {
        Objects.requireNonNull(lowPrefix, "lowPrefix");
        if (highPrefix == null || highPrefix.isEmpty()) {
            highPrefix = lowPrefix;
        }
        if (prefixLength <= 0) {
            prefixLength = Math.max(lowPrefix.length(), highPrefix.length());
        }
        fields = fields == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }

    /** A record with only a range and bank name, for tests and simple use. */
    public static BIN of(String lowPrefix, String highPrefix, String bankName) {
        return new BIN(lowPrefix, highPrefix, 0, null, null, bankName, null, null, null, null, null, null);
    }

    /** The card network, from {@link #networkCode()}. */
    @JsonProperty
    public Network network() {
        if (networkCode == null || networkCode.isEmpty()) {
            return Network.UNKNOWN;
        }
        return switch (networkCode.charAt(0)) {
            case 'V' -> Network.VISA;
            case 'M' -> Network.MASTERCARD;
            case 'D' -> Network.DISCOVER;
            case 'A' -> Network.AMEX;
            case 'N' -> Network.NETWORK_ONLY;
            default -> Network.UNKNOWN;
        };
    }

    /** Credit, debit or prepaid, from the first letter of {@link #cardTypeCode()}. */
    @JsonProperty
    public FundingType fundingType() {
        if (cardTypeCode == null || cardTypeCode.isEmpty()) {
            return FundingType.UNKNOWN;
        }
        return switch (cardTypeCode.charAt(0)) {
            case 'C' -> FundingType.CREDIT;
            case 'D' -> FundingType.DEBIT;
            case 'P' -> FundingType.PREPAID;
            default -> FundingType.UNKNOWN;
        };
    }

    /**
     * Whether a card number falls inside this record's range. Prefixes and the card number are
     * compared as text: the card must sort at or after {@code lowPrefix}, and at or before
     * {@code highPrefix} or start with it. A card number sorts after any prefix it starts with,
     * so no padding or truncation is needed.
     */
    public boolean matches(String cardNumber) {
        return isDigits(cardNumber)
                && cardNumber.length() >= Math.max(lowPrefix.length(), highPrefix.length())
                && cardNumber.compareTo(lowPrefix) >= 0
                && (cardNumber.compareTo(highPrefix) <= 0 || cardNumber.startsWith(highPrefix));
    }

    static boolean isDigits(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }
}
