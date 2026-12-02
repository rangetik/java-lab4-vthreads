package ua.kpi.comsys.vthreads;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.regex.Pattern;

public abstract class AbstractFlightHotelAggregator implements FlightHotelAggregator, AutoCloseable {

    private static final Pattern IATA_CODE = Pattern.compile("[A-Z]{3}");

    private final List<TravelProvider> providers;

    protected AbstractFlightHotelAggregator(List<TravelProvider> providers) {
        if (providers == null || providers.isEmpty() || providers.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("providers must be a non-empty list without nulls");
        }
        this.providers = List.copyOf(providers);
    }

    @Override
    public final AggregatedResult aggregateOffers(SearchQuery query) {
        validateQuery(query);

        long start = System.nanoTime();
        List<TravelOffer> offers = fetchAll(query);
        long executionTimeMs = (System.nanoTime() - start) / 1_000_000;

        return new AggregatedResult(
                "TRACE-FLIGHT-" + UUID.randomUUID(),
                query,
                List.copyOf(offers),
                executionTimeMs);
    }

    protected abstract List<TravelOffer> fetchAll(SearchQuery query);

    protected List<TravelProvider> providers() {
        return providers;
    }

    protected static List<TravelOffer> collectSuccessful(List<? extends Future<List<TravelOffer>>> futures) {
        List<TravelOffer> offers = new ArrayList<>();
        for (Future<List<TravelOffer>> future : futures) {
            try {
                offers.addAll(Objects.requireNonNullElse(future.get(), List.of()));
            } catch (ExecutionException providerFailed) {
            } catch (InterruptedException e) {
                futures.forEach(f -> f.cancel(true));
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Aggregation interrupted", e);
            }
        }
        return offers;
    }

    static void validateQuery(SearchQuery query) {
        if (query == null) {
            throw new IllegalArgumentException("query cannot be null");
        }
        requireIataCode(query.origin(), "origin");
        requireIataCode(query.destination(), "destination");
        if (query.origin().equals(query.destination())) {
            throw new IllegalArgumentException("destination must differ from origin");
        }
        LocalDate date = query.date();
        if (date == null) {
            throw new IllegalArgumentException("date cannot be null");
        }
        LocalDate today = LocalDate.now();
        LocalDate latest = today.plusYears(1);
        if (date.isBefore(today) || date.isAfter(latest)) {
            throw new IllegalArgumentException("date must be between " + today + " and " + latest);
        }
    }

    private static void requireIataCode(String code, String field) {
        if (code == null || !IATA_CODE.matcher(code).matches()) {
            throw new IllegalArgumentException(field + " must be a 3-letter uppercase IATA code");
        }
    }

    @Override
    public void close() {
    }
}