package ua.kpi.comsys.vthreads;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class CompletableFutureFlightHotelAggregator extends AbstractFlightHotelAggregator {

    private final ExecutorService pool;

    public CompletableFutureFlightHotelAggregator(int poolSize) {
        this(poolSize, SimulatedTravelProvider.defaultProviders());
    }

    public CompletableFutureFlightHotelAggregator(int poolSize, List<TravelProvider> providers) {
        super(providers);
        if (poolSize <= 0) {
            throw new IllegalArgumentException("poolSize must be greater than 0");
        }
        this.pool = new ThreadPoolExecutor(
                poolSize, poolSize,
                0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(),
                Thread.ofPlatform().name("cf-provider-", 0).factory());
    }

    @Override
    protected List<TravelOffer> fetchAll(SearchQuery query) {
        List<CompletableFuture<List<TravelOffer>>> futures = providers().stream()
                .map(provider -> CompletableFuture
                        .supplyAsync(() -> provider.search(query), pool)
                        .exceptionally(error -> List.of()))
                .toList();

        return CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new))
                .thenApply(allDone -> futures.stream()
                        .map(CompletableFuture::join)
                        .map(offers -> Objects.requireNonNullElse(offers, List.<TravelOffer>of()))
                        .flatMap(List::stream)
                        .toList())
                .join();
    }

    @Override
    public void close() {
        pool.close();
    }
}