package ua.kpi.comsys.vthreads;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

public final class PerformanceBenchmarkMain {

    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    private static final List<SearchQuery> QUERIES = sampleQueries();

    private PerformanceBenchmarkMain() {
    }

    public static void main(String[] args) {
        Config config = Config.parse(args);
        System.out.printf("Java %s, CPU cores: %d, max heap: %d MB%n",
                Runtime.version(), Runtime.getRuntime().availableProcessors(),
                Runtime.getRuntime().maxMemory() / (1024 * 1024));
        System.out.printf("Requests: %d, warm-up: %d, platform pool size: %d%n",
                config.requests(), config.warmup(), config.poolSize());

        List<Result> results = List.of(
                benchmark("ThreadPoolExecutor",
                        () -> new ThreadPoolFlightHotelAggregator(config.poolSize()), config),
                benchmark("CompletableFuture",
                        () -> new CompletableFutureFlightHotelAggregator(config.poolSize()), config),
                benchmark("Virtual Threads",
                        VirtualThreadFlightHotelAggregator::new, config));

        printReport(results);
    }

    static Result benchmark(String approach,
                            Supplier<? extends AbstractFlightHotelAggregator> factory,
                            Config config) {
        System.out.printf("%n=== %s ===%n", approach);
        try (AbstractFlightHotelAggregator aggregator = factory.get()) {
            System.out.printf("Warm-up phase: %d requests...%n", config.warmup());
            runLoad(aggregator, config.warmup());

            System.gc();
            THREADS.resetPeakThreadCount();

            System.out.printf("Execution phase: %d requests...%n", config.requests());
            Load load = runLoad(aggregator, config.requests());

            Result result = new Result(approach, config.requests(), load.totalMs(),
                    config.requests() * 1000.0 / Math.max(load.totalMs(), 1),
                    percentileMs(load.latenciesNanos(), 50),
                    percentileMs(load.latenciesNanos(), 95),
                    percentileMs(load.latenciesNanos(), 99),
                    THREADS.getPeakThreadCount(),
                    load.peakHeapMb(),
                    load.errors());
            System.out.printf("Done in %d ms%n", result.totalMs());
            return result;
        }
    }

    static Load runLoad(FlightHotelAggregator aggregator, int count) {
        AtomicInteger completed = new AtomicInteger();
        AtomicInteger errors = new AtomicInteger();
        List<Future<Long>> futures = new ArrayList<>(count);

        try (LoadMonitor monitor = new LoadMonitor(completed, count)) {
            long start = System.nanoTime();
            try (ExecutorService clients = Executors.newVirtualThreadPerTaskExecutor()) {
                for (int i = 0; i < count; i++) {
                    SearchQuery query = QUERIES.get(i % QUERIES.size());
                    futures.add(clients.submit(() -> timedRequest(aggregator, query, completed, errors)));
                }
            }
            long totalMs = (System.nanoTime() - start) / 1_000_000;

            long[] latencies = futures.stream().mapToLong(Future::resultNow).sorted().toArray();
            return new Load(totalMs, latencies, monitor.peakHeapMb(), errors.get());
        }
    }

    private static long timedRequest(FlightHotelAggregator aggregator, SearchQuery query,
                                     AtomicInteger completed, AtomicInteger errors) {
        long start = System.nanoTime();
        try {
            aggregator.aggregateOffers(query);
        } catch (RuntimeException e) {
            errors.incrementAndGet();
        } finally {
            completed.incrementAndGet();
        }
        return System.nanoTime() - start;
    }

    static double percentileMs(long[] sortedNanos, int percentile) {
        if (sortedNanos.length == 0) {
            return 0;
        }
        int rank = (int) Math.ceil(percentile / 100.0 * sortedNanos.length);
        int index = Math.min(Math.max(rank, 1), sortedNanos.length) - 1;
        return sortedNanos[index] / 1_000_000.0;
    }

    static long usedHeapMb() {
        Runtime runtime = Runtime.getRuntime();
        return (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024);
    }

    private static void printReport(List<Result> results) {
        System.out.printf("%n%-20s %9s %11s %12s %10s %10s %10s %12s %10s %7s%n",
                "Approach", "Requests", "Total, ms", "Throughput", "p50, ms", "p95, ms", "p99, ms",
                "Peak OS thr", "Heap, MB", "Errors");
        for (Result r : results) {
            System.out.printf("%-20s %9d %11d %12.1f %10.1f %10.1f %10.1f %12d %10d %7d%n",
                    r.approach(), r.requests(), r.totalMs(), r.throughput(),
                    r.p50Ms(), r.p95Ms(), r.p99Ms(), r.peakPlatformThreads(), r.heapMb(), r.errors());
        }
        System.out.println("Throughput = ops/sec. Peak OS thr = ThreadMXBean.getPeakThreadCount() "
                + "(platform threads only, virtual threads are not counted).");
    }

    private static List<SearchQuery> sampleQueries() {
        List<String> airports = List.of("KBP", "LHR", "JFK", "CDG", "FRA");
        LocalDate date = LocalDate.now().plusDays(30);
        List<SearchQuery> queries = new ArrayList<>();
        for (String origin : airports) {
            for (String destination : airports) {
                if (!origin.equals(destination)) {
                    queries.add(new SearchQuery(origin, destination, date));
                }
            }
        }
        return List.copyOf(queries);
    }

    record Config(int requests, int warmup, int poolSize) {

        static final int DEFAULT_REQUESTS = 10_000;
        static final int DEFAULT_WARMUP = 1_000;
        static final int DEFAULT_POOL_SIZE = 10;

        Config {
            if (requests <= 0 || warmup < 0 || poolSize <= 0) {
                throw new IllegalArgumentException("requests and pool-size must be > 0, warmup must be >= 0");
            }
        }

        static Config parse(String[] args) {
            int requests = DEFAULT_REQUESTS;
            int warmup = DEFAULT_WARMUP;
            int poolSize = DEFAULT_POOL_SIZE;
            for (String arg : args) {
                String[] parts = arg.split("=", 2);
                if (parts.length != 2) {
                    throw new IllegalArgumentException("Expected --name=value, got: " + arg);
                }
                int value = Integer.parseInt(parts[1]);
                switch (parts[0]) {
                    case "--requests" -> requests = value;
                    case "--warmup" -> warmup = value;
                    case "--pool-size" -> poolSize = value;
                    default -> throw new IllegalArgumentException("Unknown option: " + parts[0]);
                }
            }
            return new Config(requests, warmup, poolSize);
        }
    }

    record Load(long totalMs, long[] latenciesNanos, long peakHeapMb, int errors) {
    }

    record Result(String approach, int requests, long totalMs, double throughput,
                  double p50Ms, double p95Ms, double p99Ms,
                  int peakPlatformThreads, long heapMb, int errors) {
    }

    private static final class LoadMonitor implements AutoCloseable {

        private final AtomicLong peakHeapMb = new AtomicLong(usedHeapMb());
        private final Thread thread;

        LoadMonitor(AtomicInteger completed, int total) {
            this.thread = Thread.ofVirtual().start(() -> {
                long nextReport = System.nanoTime() + 10_000_000_000L;
                while (!Thread.currentThread().isInterrupted()) {
                    peakHeapMb.accumulateAndGet(usedHeapMb(), Math::max);
                    if (System.nanoTime() >= nextReport) {
                        System.out.printf("  progress: %d / %d%n", completed.get(), total);
                        nextReport += 10_000_000_000L;
                    }
                    try {
                        Thread.sleep(20);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            });
        }

        long peakHeapMb() {
            peakHeapMb.accumulateAndGet(usedHeapMb(), Math::max);
            return peakHeapMb.get();
        }

        @Override
        public void close() {
            thread.interrupt();
            try {
                thread.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}