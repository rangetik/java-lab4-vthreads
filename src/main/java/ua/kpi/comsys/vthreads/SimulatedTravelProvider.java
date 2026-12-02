package ua.kpi.comsys.vthreads;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public final class SimulatedTravelProvider implements TravelProvider {

    public static final long DEFAULT_MIN_DELAY_MS = 200;
    public static final long DEFAULT_MAX_DELAY_MS = 800;
    public static final double DEFAULT_FAILURE_PROBABILITY = 0.15;

    private static final long MIN_PRICE_CENTS = 5_000;      // 50.00 USD
    private static final long MAX_PRICE_CENTS = 250_000;    // 2500.00 USD

    private final String name;
    private final long minDelayMs;
    private final long maxDelayMs;
    private final double failureProbability;

    public SimulatedTravelProvider(String name) {
        this(name, DEFAULT_MIN_DELAY_MS, DEFAULT_MAX_DELAY_MS, DEFAULT_FAILURE_PROBABILITY);
    }

    public SimulatedTravelProvider(String name, long minDelayMs, long maxDelayMs, double failureProbability) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name cannot be blank");
        }
        if (minDelayMs < 0 || maxDelayMs < minDelayMs) {
            throw new IllegalArgumentException("delays must satisfy 0 <= minDelayMs <= maxDelayMs");
        }
        if (failureProbability < 0.0 || failureProbability > 1.0) {
            throw new IllegalArgumentException("failureProbability must be in [0.0, 1.0]");
        }
        this.name = name;
        this.minDelayMs = minDelayMs;
        this.maxDelayMs = maxDelayMs;
        this.failureProbability = failureProbability;
    }

    public static List<TravelProvider> defaultProviders() {
        return List.of(
                new SimulatedTravelProvider("SkyScanner"),
                new SimulatedTravelProvider("Booking"),
                new SimulatedTravelProvider("Expedia"));
    }

    public String name() {
        return name;
    }

    @Override
    public List<TravelOffer> search(SearchQuery query) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        sleep(random.nextLong(minDelayMs, maxDelayMs + 1));

        if (random.nextDouble() < failureProbability) {
            throw new RuntimeException("Provider timeout");
        }

        int count = random.nextInt(1, 4);
        List<TravelOffer> offers = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            BigDecimal price = BigDecimal.valueOf(random.nextLong(MIN_PRICE_CENTS, MAX_PRICE_CENTS + 1), 2);
            double rating = Math.round(random.nextDouble(1.0, 5.0) * 10) / 10.0;
            String details = "%s %s-%s %s, option %d"
                    .formatted(name, query.origin(), query.destination(), query.date(), i);
            offers.add(new TravelOffer(name, price, rating, details));
        }
        return offers;
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Provider interrupted", e);
        }
    }
}