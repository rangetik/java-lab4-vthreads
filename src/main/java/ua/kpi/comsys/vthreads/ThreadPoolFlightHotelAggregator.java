package ua.kpi.comsys.vthreads;

import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class ThreadPoolFlightHotelAggregator extends AbstractFlightHotelAggregator {

    private final ThreadPoolExecutor pool;

    public ThreadPoolFlightHotelAggregator(int poolSize) {
        this(poolSize, SimulatedTravelProvider.defaultProviders());
    }

    public ThreadPoolFlightHotelAggregator(int poolSize, List<TravelProvider> providers) {
        super(providers);
        if (poolSize <= 0) {
            throw new IllegalArgumentException("poolSize must be greater than 0");
        }
        this.pool = new ThreadPoolExecutor(
                poolSize, poolSize,
                0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(),
                Thread.ofPlatform().name("tp-provider-", 0).factory());
    }

    @Override
    protected List<TravelOffer> fetchAll(SearchQuery query) {
        List<Future<List<TravelOffer>>> futures = providers().stream()
                .map(provider -> pool.submit(() -> provider.search(query)))
                .toList();
        return collectSuccessful(futures);
    }

    @Override
    public void close() {
        pool.close();
    }
}