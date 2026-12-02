package ua.kpi.comsys.vthreads;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SearchQueryValidationTest {

    private static final LocalDate NEXT_MONTH = LocalDate.now().plusMonths(1);

    private static void assertInvalid(SearchQuery query) {
        assertThrows(IllegalArgumentException.class, () -> AbstractFlightHotelAggregator.validateQuery(query));
    }

    @Test
    @DisplayName("коректний запит проходить валідацію")
    void validQuery() {
        assertDoesNotThrow(() -> AbstractFlightHotelAggregator.validateQuery(
                new SearchQuery("KBP", "LHR", NEXT_MONTH)));
    }

    @Test
    @DisplayName("query == null -> IllegalArgumentException")
    void nullQuery() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> AbstractFlightHotelAggregator.validateQuery(null));
        assertEquals("query cannot be null", ex.getMessage());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "kbp", "Kbp", "KB", "KBPX", "K1P", " KBP", "КБП"})
    @DisplayName("origin не IATA-код -> IllegalArgumentException")
    void invalidOrigin(String origin) {
        assertInvalid(new SearchQuery(origin, "LHR", NEXT_MONTH));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "lhr", "LH", "LHRR", "L-R"})
    @DisplayName("destination не IATA-код -> IllegalArgumentException")
    void invalidDestination(String destination) {
        assertInvalid(new SearchQuery("KBP", destination, NEXT_MONTH));
    }

    @Test
    @DisplayName("destination == origin -> IllegalArgumentException")
    void sameOriginAndDestination() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> AbstractFlightHotelAggregator.validateQuery(new SearchQuery("KBP", "KBP", NEXT_MONTH)));
        assertEquals("destination must differ from origin", ex.getMessage());
    }

    @Test
    @DisplayName("date == null -> IllegalArgumentException")
    void nullDate() {
        assertInvalid(new SearchQuery("KBP", "LHR", null));
    }

    @Test
    @DisplayName("дата в минулому -> IllegalArgumentException")
    void pastDate() {
        assertInvalid(new SearchQuery("KBP", "LHR", LocalDate.now().minusDays(1)));
    }

    @Test
    @DisplayName("дата далі ніж через рік -> IllegalArgumentException")
    void tooFarDate() {
        assertInvalid(new SearchQuery("KBP", "LHR", LocalDate.now().plusYears(1).plusDays(1)));
    }

    @Test
    @DisplayName("межі діапазону: сьогодні та рівно через рік — допустимі")
    void boundaryDates() {
        assertDoesNotThrow(() -> AbstractFlightHotelAggregator.validateQuery(
                new SearchQuery("KBP", "LHR", LocalDate.now())));
        assertDoesNotThrow(() -> AbstractFlightHotelAggregator.validateQuery(
                new SearchQuery("KBP", "LHR", LocalDate.now().plusYears(1))));
    }
}