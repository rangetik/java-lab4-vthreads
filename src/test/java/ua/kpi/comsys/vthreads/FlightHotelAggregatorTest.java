package ua.kpi.comsys.vthreads;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Named.named;

class FlightHotelAggregatorTest {

    private static final SearchQuery QUERY = new SearchQuery("KBP", "LHR", LocalDate.now().plusDays(14));

    static Stream<Named<Function<List<TravelProvider>, AbstractFlightHotelAggregator>>> allAggregators() {
        return Stream.of(
                named("ThreadPoolExecutor", providers -> new ThreadPoolFlightHotelAggregator(10, providers)),
                named("CompletableFuture", providers -> new CompletableFutureFlightHotelAggregator(10, providers)),
                named("Virtual Threads", VirtualThreadFlightHotelAggregator::new));
    }

    static Stream<Named<Function<List<TravelProvider>, AbstractFlightHotelAggregator>>> interruptibleAggregators() {
        return Stream.of(
                named("ThreadPoolExecutor", providers -> new ThreadPoolFlightHotelAggregator(10, providers)),
                named("Virtual Threads", VirtualThreadFlightHotelAggregator::new));
    }

    private static TravelOffer offer(String provider) {
        return new TravelOffer(provider, new BigDecimal("199.99"), 4.5, provider + " offer");
    }

    private static TravelProvider ok(String name) {
        return query -> List.of(offer(name));
    }

    private static TravelProvider failing() {
        return query -> {
            throw new RuntimeException("Provider timeout");
        };
    }

    private static TravelProvider slow(String name, long delayMs) {
        return new SimulatedTravelProvider(name, delayMs, delayMs, 0.0);
    }

    private static List<String> providerNames(AggregatedResult result) {
        return result.offers().stream().map(TravelOffer::providerName).sorted().toList();
    }

    @ParameterizedTest
    @MethodSource("allAggregators")
    @DisplayName("усі провайдери успішні -> пропозиції об'єднуються")
    void mergesOffersFromAllProviders(Function<List<TravelProvider>, AbstractFlightHotelAggregator> factory) {
        try (var aggregator = factory.apply(List.of(ok("SkyScanner"), ok("Booking"), ok("Expedia")))) {
            AggregatedResult result = aggregator.aggregateOffers(QUERY);

            assertEquals(List.of("Booking", "Expedia", "SkyScanner"), providerNames(result));
            assertEquals(QUERY, result.query());
            assertTrue(result.traceId().startsWith("TRACE-FLIGHT-"));
            UUID.fromString(result.traceId().substring("TRACE-FLIGHT-".length()));
            assertTrue(result.executionTimeMs() >= 0);
        }
    }

    @ParameterizedTest
    @MethodSource("allAggregators")
    @DisplayName("провайдер зі збоєм ігнорується, решта результатів залишається")
    void ignoresFailedProvider(Function<List<TravelProvider>, AbstractFlightHotelAggregator> factory) {
        try (var aggregator = factory.apply(List.of(ok("SkyScanner"), failing(), ok("Expedia")))) {
            AggregatedResult result = aggregator.aggregateOffers(QUERY);

            assertEquals(List.of("Expedia", "SkyScanner"), providerNames(result));
        }
    }

    @ParameterizedTest
    @MethodSource("allAggregators")
    @DisplayName("усі провайдери впали -> порожній список, без винятку")
    void allProvidersFailed(Function<List<TravelProvider>, AbstractFlightHotelAggregator> factory) {
        try (var aggregator = factory.apply(List.of(failing(), failing(), failing()))) {
            assertTrue(aggregator.aggregateOffers(QUERY).offers().isEmpty());
        }
    }

    @ParameterizedTest
    @MethodSource("allAggregators")
    @DisplayName("провайдер повернув null -> вважається порожнім списком")
    void nullResultTreatedAsEmpty(Function<List<TravelProvider>, AbstractFlightHotelAggregator> factory) {
        try (var aggregator = factory.apply(List.of(query -> null, ok("Booking")))) {
            assertEquals(List.of("Booking"), providerNames(aggregator.aggregateOffers(QUERY)));
        }
    }

    @ParameterizedTest
    @MethodSource("allAggregators")
    @DisplayName("некоректний запит -> IllegalArgumentException, провайдери не викликаються")
    void invalidQueryRejected(Function<List<TravelProvider>, AbstractFlightHotelAggregator> factory) {
        AtomicInteger calls = new AtomicInteger();
        TravelProvider counting = query -> {
            calls.incrementAndGet();
            return List.of();
        };
        try (var aggregator = factory.apply(List.of(counting))) {
            assertThrows(IllegalArgumentException.class,
                    () -> aggregator.aggregateOffers(new SearchQuery("kbp", "LHR", LocalDate.now().plusDays(1))));
            assertThrows(IllegalArgumentException.class, () -> aggregator.aggregateOffers(null));
            assertEquals(0, calls.get());
        }
    }

    @ParameterizedTest
    @MethodSource("allAggregators")
    @Timeout(5)
    @DisplayName("провайдери опитуються паралельно: 3 x 300 мс завершуються швидше за 600 мс")
    void providersAreCalledInParallel(Function<List<TravelProvider>, AbstractFlightHotelAggregator> factory) {
        try (var aggregator = factory.apply(List.of(slow("A", 300), slow("B", 300), slow("C", 300)))) {
            AggregatedResult result = aggregator.aggregateOffers(QUERY);

            assertTrue(result.executionTimeMs() >= 300, "took " + result.executionTimeMs() + " ms");
            assertTrue(result.executionTimeMs() < 600, "took " + result.executionTimeMs() + " ms");
        }
    }

    @ParameterizedTest
    @MethodSource("allAggregators")
    @DisplayName("після повернення результату жодна підзадача не продовжує працювати")
    void noRunningSubtasksAfterReturn(Function<List<TravelProvider>, AbstractFlightHotelAggregator> factory) {
        AtomicInteger finished = new AtomicInteger();
        TravelProvider tracked = query -> {
            try {
                return slow("T", 50).search(query);
            } finally {
                finished.incrementAndGet();
            }
        };
        try (var aggregator = factory.apply(List.of(tracked, tracked, tracked))) {
            aggregator.aggregateOffers(QUERY);

            assertEquals(3, finished.get());
        }
    }

    @ParameterizedTest
    @MethodSource("interruptibleAggregators")
    @Timeout(5)
    @DisplayName("переривання потоку-клієнта -> IllegalStateException, підзадачі скасовуються")
    void interruptedWhileWaiting(Function<List<TravelProvider>, AbstractFlightHotelAggregator> factory) {
        try (var aggregator = factory.apply(List.of(slow("A", 3_000), slow("B", 3_000)))) {
            Thread.currentThread().interrupt();

            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> aggregator.aggregateOffers(QUERY));

            assertEquals("Aggregation interrupted", ex.getMessage());
            assertTrue(Thread.interrupted());
        }
    }

    @Test
    @DisplayName("пул закрито -> нові запити відхиляються (ресурси звільнено)")
    void closedPoolsRejectNewWork() {
        var threadPool = new ThreadPoolFlightHotelAggregator(2, List.of(ok("A")));
        threadPool.close();
        assertThrows(RejectedExecutionException.class, () -> threadPool.aggregateOffers(QUERY));

        var completable = new CompletableFutureFlightHotelAggregator(2, List.of(ok("A")));
        completable.close();
        assertThrows(RejectedExecutionException.class, () -> completable.aggregateOffers(QUERY));
    }

    @Test
    @DisplayName("некоректні параметри конструкторів -> IllegalArgumentException")
    void invalidConstructorArguments() {
        List<TravelProvider> providers = List.of(ok("A"));
        List<TravelProvider> withNull = new ArrayList<>();
        withNull.add(null);

        assertThrows(IllegalArgumentException.class, () -> new ThreadPoolFlightHotelAggregator(0, providers));
        assertThrows(IllegalArgumentException.class, () -> new CompletableFutureFlightHotelAggregator(-1, providers));
        assertThrows(IllegalArgumentException.class, () -> new VirtualThreadFlightHotelAggregator(null));
        assertThrows(IllegalArgumentException.class, () -> new VirtualThreadFlightHotelAggregator(List.of()));
        assertThrows(IllegalArgumentException.class, () -> new VirtualThreadFlightHotelAggregator(withNull));
    }

    @Test
    @DisplayName("конструктори за замовчуванням використовують 3 провайдери з умови")
    void defaultConstructors() {
        try (var a = new ThreadPoolFlightHotelAggregator(1);
             var b = new CompletableFutureFlightHotelAggregator(1);
             var c = new VirtualThreadFlightHotelAggregator()) {
            assertEquals(3, a.providers().size());
            assertEquals(3, b.providers().size());
            assertEquals(3, c.providers().size());
        }
    }

    @Test
    @Timeout(10)
    @DisplayName("Virtual Threads: 2 000 одночасних запитів по 200 мс укладаються в секунди")
    void virtualThreadsScale() throws Exception {
        List<TravelProvider> providers = List.of(slow("A", 200), slow("B", 200), slow("C", 200));
        try (var aggregator = new VirtualThreadFlightHotelAggregator(providers);
             ExecutorService clients = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<AggregatedResult>> results = new ArrayList<>();
            for (int i = 0; i < 2_000; i++) {
                results.add(clients.submit(() -> aggregator.aggregateOffers(QUERY)));
            }
            for (Future<AggregatedResult> result : results) {
                assertTrue(result.get().offers().size() >= 3);
            }
        }
    }
}