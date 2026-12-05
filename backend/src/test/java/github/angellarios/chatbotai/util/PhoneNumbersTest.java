package github.angellarios.chatbotai.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class PhoneNumbersTest {

    @Test
    void dropsTheMarkerWhatsAppAddsAndWritesThePlus() {
        assertThat(PhoneNumbers.canonical("5217712710797")).contains("+527712710797");
    }

    @Test
    void asksTheAdminForTheCountryCodeInsteadOfGuessingIt() {
        assertThat(PhoneNumbers.hasCountryCode("+52 771 271 0797")).isTrue();
        assertThat(PhoneNumbers.hasCountryCode("  +527712710797")).isTrue();
        assertThat(PhoneNumbers.hasCountryCode("771 271 0797")).isFalse();
        assertThat(PhoneNumbers.hasCountryCode("527712710797")).isFalse();
        assertThat(PhoneNumbers.hasCountryCode(null)).isFalse();
    }

    @Test
    void keepsOnlyDigits() {
        assertThat(PhoneNumbers.canonical("+52 (55) 1234-5678")).contains("+525512345678");
    }

    @Test
    void foldsTheMexicanMobileMarker() {
        assertThat(PhoneNumbers.canonical("5215512345678")).contains("+525512345678");
        assertThat(PhoneNumbers.canonical("525512345678")).contains("+525512345678");
        assertThat(PhoneNumbers.canonical("+52 1 55 1234 5678")).contains("+525512345678");
    }

    @Test
    void otherCountriesAreLeftAlone() {
        assertThat(PhoneNumbers.canonical("+1 415 555 2671")).contains("+14155552671");
        assertThat(PhoneNumbers.canonical("5219999999")).contains("+5219999999"); // 521 but not 13 digits
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"abc", "1234567", "1234567890123456"})
    void rejectsWhatCannotBeAPhone(String input) {
        assertThat(PhoneNumbers.canonical(input)).isEqualTo(Optional.empty());
    }

    @Test
    void listsEveryFormOfAMexicanLine() {
        assertThat(PhoneNumbers.variants("+525512345678")).containsExactly("+525512345678", "525512345678", "5215512345678");
        assertThat(PhoneNumbers.variants("+14155552671")).containsExactly("+14155552671", "14155552671");
    }

    @Test
    void describesTheShapeOfANumberWithoutShowingIt() {
        assertThat(PhoneNumbers.shape("5217712710797")).isEqualTo("521..(13 chars)");
        assertThat(PhoneNumbers.shape("+527712710797")).isEqualTo("+52..(13 chars)");
        assertThat(PhoneNumbers.shape(null)).isEqualTo("empty");
    }

    @Test
    void masksAllButTheLastFourDigits() {
        assertThat(PhoneNumbers.mask("525512345678")).isEqualTo("***5678");
        assertThat(PhoneNumbers.mask("12")).isEqualTo("***12");
        assertThat(PhoneNumbers.mask(null)).isEqualTo("***");
    }
}
