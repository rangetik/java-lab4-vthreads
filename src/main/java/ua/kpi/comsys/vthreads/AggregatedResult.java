package ua.kpi.comsys.vthreads;

import java.util.List;

public record AggregatedResult(
        String traceId,
        SearchQuery query,
        List<TravelOffer> offers,
        long executionTimeMs
) {
}