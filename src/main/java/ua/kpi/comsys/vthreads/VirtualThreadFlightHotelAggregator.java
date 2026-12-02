package ua.kpi.comsys.vthreads;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class VirtualThreadFlightHotelAggregator extends AbstractFlightHotelAggregator {

    public VirtualThreadFlightHotelAggregator() {
        this(SimulatedTravelProvider.defaultProviders());
    }

    public VirtualThreadFlightHotelAggregator(List<TravelProvider> providers) {
        super(providers);
    }

    @Override
    protected List<TravelOffer> fetchAll(SearchQuery query) {
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<List<TravelOffer>>> futures = providers().stream()
                    .map(provider -> executor.submit(() -> provider.search(query)))
                    .toList();
            return collectSuccessful(futures);
        }
    }
}