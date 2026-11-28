package chaoyang.tong.binservice.bin;

import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One detail ({@code D}) record of the Fiserv BIN file: a card-number prefix, or a range of prefixes,
 * allocated to a bank.
 *
 * <p>Prefixes are strings so leading zeros and their length are kept; a single prefix has
 * {@code lowPrefix == highPrefix}. {@code fields} holds every field of the record by name, including
 * those not yet mapped to a property, so nothing in the line is lost. See {@link BinRecordLayout}.
 *
 * <p>BINs are ordered by {@code lowPrefix} as text, the order of the Fiserv file. This ordering is
 * used for binary search and is not consistent with {@link #equals(Object)}, which compares every field.
 */
@JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.ANY,
        getterVisibility = JsonAutoDetect.Visibility.NONE,
        isGetterVisibility = JsonAutoDetect.Visibility.NONE)
public final class Bin implements Comparable<Bin> {

    public enum Network { VISA, MASTERCARD, DISCOVER, AMEX, NETWORK_ONLY, UNKNOWN }

    public enum FundingType { CREDIT, DEBIT, PREPAID, UNKNOWN }

    private final String lowPrefix;
    private final String highPrefix;
    private final int prefixLength;
    private final Integer cardNumberLength;
    private final Integer maxCardNumberLength;
    private final String bankName;
    private final String country;
    private final String networkCode;
    private final String cardTypeCode;
    private final String currencyCode;
    private final LocalDate lastUpdated;
    private final Map<String, String> fields;

    /**
     * @param lowPrefix           first prefix of the range
     * @param highPrefix          last prefix of the range; {@code null} or empty means {@code lowPrefix}
     * @param prefixLength        number of digits in the prefix; 0 means the prefix's length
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
    public Bin(String lowPrefix, String highPrefix, int prefixLength, Integer cardNumberLength,
               Integer maxCardNumberLength, String bankName, String country, String networkCode,
               String cardTypeCode, String currencyCode, LocalDate lastUpdated, Map<String, String> fields) {
        this.lowPrefix = Objects.requireNonNull(lowPrefix, "lowPrefix");
        this.highPrefix = highPrefix == null || highPrefix.isEmpty() ? lowPrefix : highPrefix;
        this.prefixLength = prefixLength > 0 ? prefixLength : Math.max(this.lowPrefix.length(), this.highPrefix.length());
        this.cardNumberLength = cardNumberLength;
        this.maxCardNumberLength = maxCardNumberLength;
        this.bankName = bankName;
        this.country = country;
        this.networkCode = networkCode;
        this.cardTypeCode = cardTypeCode;
        this.currencyCode = currencyCode;
        this.lastUpdated = lastUpdated;
        this.fields = fields == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }

    /** A record with only a range and bank name, for tests and simple use. */
    public static Bin of(String lowPrefix, String highPrefix, String bankName) {
        return new Bin(lowPrefix, highPrefix, 0, null, null, bankName, null, null, null, null, null, null);
    }

    /** Orders by {@code lowPrefix} as text. */
    @Override
    public int compareTo(Bin other) {
        return lowPrefix.compareTo(other.lowPrefix);
    }

    public String lowPrefix() {
        return lowPrefix;
    }

    public String highPrefix() {
        return highPrefix;
    }

    public int prefixLength() {
        return prefixLength;
    }

    public Integer cardNumberLength() {
        return cardNumberLength;
    }

    public Integer maxCardNumberLength() {
        return maxCardNumberLength;
    }

    public String bankName() {
        return bankName;
    }

    public String country() {
        return country;
    }

    public String networkCode() {
        return networkCode;
    }

    public String cardTypeCode() {
        return cardTypeCode;
    }

    public String currencyCode() {
        return currencyCode;
    }

    public LocalDate lastUpdated() {
        return lastUpdated;
    }

    public Map<String, String> fields() {
        return fields;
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

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        return o instanceof Bin other
                && prefixLength == other.prefixLength
                && lowPrefix.equals(other.lowPrefix)
                && highPrefix.equals(other.highPrefix)
                && Objects.equals(cardNumberLength, other.cardNumberLength)
                && Objects.equals(maxCardNumberLength, other.maxCardNumberLength)
                && Objects.equals(bankName, other.bankName)
                && Objects.equals(country, other.country)
                && Objects.equals(networkCode, other.networkCode)
                && Objects.equals(cardTypeCode, other.cardTypeCode)
                && Objects.equals(currencyCode, other.currencyCode)
                && Objects.equals(lastUpdated, other.lastUpdated)
                && fields.equals(other.fields);
    }

    @Override
    public int hashCode() {
        return Objects.hash(lowPrefix, highPrefix, prefixLength, cardNumberLength, maxCardNumberLength, bankName,
                country, networkCode, cardTypeCode, currencyCode, lastUpdated, fields);
    }

    @Override
    public String toString() {
        return "BIN[" + lowPrefix + "-" + highPrefix + ", " + bankName + ", " + network() + ", " + fundingType() + "]";
    }
}
