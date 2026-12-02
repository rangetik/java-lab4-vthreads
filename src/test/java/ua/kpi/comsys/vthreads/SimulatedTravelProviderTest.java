package ua.kpi.comsys.vthreads;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimulatedTravelProviderTest {

    private static final SearchQuery QUERY = new SearchQuery("KBP", "CDG", LocalDate.now().plusDays(10));
    private static final BigDecimal MIN_PRICE = new BigDecimal("50.00");
    private static final BigDecimal MAX_PRICE = new BigDecimal("2500.00");

    @Test
    @DisplayName("успішна відповідь: 1-3 пропозиції в межах діапазонів ціни та рейтингу")
    void generatesValidOffers() {
        SimulatedTravelProvider provider = new SimulatedTravelProvider("Booking", 0, 0, 0.0);

        for (int attempt = 0; attempt < 200; attempt++) {
            List<TravelOffer> offers = provider.search(QUERY);

            assertTrue(offers.size() >= 1 && offers.size() <= 3);
            for (TravelOffer offer : offers) {
                assertEquals("Booking", offer.providerName());
                assertTrue(offer.price().compareTo(MIN_PRICE) >= 0 && offer.price().compareTo(MAX_PRICE) <= 0);
                assertEquals(2, offer.price().scale());
                assertTrue(offer.rating() >= 1.0 && offer.rating() <= 5.0);
                assertTrue(offer.details().contains("KBP-CDG"));
            }
        }
    }

    @Test
    @DisplayName("імовірність збою 1.0 -> RuntimeException(\"Provider timeout\")")
    void alwaysFails() {
        SimulatedTravelProvider provider = new SimulatedTravelProvider("Expedia", 0, 0, 1.0);

        RuntimeException ex = assertThrows(RuntimeException.class, () -> provider.search(QUERY));
        assertEquals("Provider timeout", ex.getMessage());
    }

    @Test
    @DisplayName("Thread.sleep імітує затримку мережі")
    void respectsDelay() {
        SimulatedTravelProvider provider = new SimulatedTravelProvider("SkyScanner", 100, 100, 0.0);

        long start = System.nanoTime();
        provider.search(QUERY);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertTrue(elapsedMs >= 100, "elapsed " + elapsedMs + " ms");
    }

    @Test
    @Timeout(2)
    @DisplayName("переривання під час очікування -> RuntimeException, прапорець interrupt зберігається")
    void interruptedSleep() {
        SimulatedTravelProvider provider = new SimulatedTravelProvider("SkyScanner", 5_000, 5_000, 0.0);
        Thread.currentThread().interrupt();

        RuntimeException ex = assertThrows(RuntimeException.class, () -> provider.search(QUERY));

        assertEquals("Provider interrupted", ex.getMessage());
        assertTrue(Thread.interrupted());
    }

    @Test
    @DisplayName("три провайдери за замовчуванням з умови")
    void defaultProviders() {
        List<String> names = SimulatedTravelProvider.defaultProviders().stream()
                .map(provider -> ((SimulatedTravelProvider) provider).name())
                .toList();

        assertEquals(List.of("SkyScanner", "Booking", "Expedia"), names);
    }

    @Test
    @DisplayName("некоректні параметри конструктора -> IllegalArgumentException")
    void invalidConstructorArguments() {
        assertThrows(IllegalArgumentException.class, () -> new SimulatedTravelProvider(null));
        assertThrows(IllegalArgumentException.class, () -> new SimulatedTravelProvider(" "));
        assertThrows(IllegalArgumentException.class, () -> new SimulatedTravelProvider("A", -1, 10, 0.1));
        assertThrows(IllegalArgumentException.class, () -> new SimulatedTravelProvider("A", 10, 5, 0.1));
        assertThrows(IllegalArgumentException.class, () -> new SimulatedTravelProvider("A", 0, 0, -0.1));
        assertThrows(IllegalArgumentException.class, () -> new SimulatedTravelProvider("A", 0, 0, 1.1));
        assertFalse(new SimulatedTravelProvider("A").name().isBlank());
    }
}