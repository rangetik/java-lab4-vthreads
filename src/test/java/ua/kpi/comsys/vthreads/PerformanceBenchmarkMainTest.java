package ua.kpi.comsys.vthreads;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerformanceBenchmarkMainTest {

    @Test
    @DisplayName("параметри за замовчуванням: 10 000 запитів, 1 000 прогріву, пул 10")
    void defaultConfig() {
        PerformanceBenchmarkMain.Config config = PerformanceBenchmarkMain.Config.parse(new String[0]);

        assertEquals(new PerformanceBenchmarkMain.Config(10_000, 1_000, 10), config);
    }

    @Test
    @DisplayName("параметри з командного рядка")
    void customConfig() {
        PerformanceBenchmarkMain.Config config = PerformanceBenchmarkMain.Config.parse(
                new String[]{"--requests=500", "--warmup=50", "--pool-size=100"});

        assertEquals(new PerformanceBenchmarkMain.Config(500, 50, 100), config);
    }

    @Test
    @DisplayName("некоректні параметри -> виняток")
    void invalidConfig() {
        assertThrows(IllegalArgumentException.class,
                () -> PerformanceBenchmarkMain.Config.parse(new String[]{"--requests"}));
        assertThrows(IllegalArgumentException.class,
                () -> PerformanceBenchmarkMain.Config.parse(new String[]{"--threads=5"}));
        assertThrows(IllegalArgumentException.class,
                () -> PerformanceBenchmarkMain.Config.parse(new String[]{"--requests=0"}));
        assertThrows(NumberFormatException.class,
                () -> PerformanceBenchmarkMain.Config.parse(new String[]{"--requests=abc"}));
    }

    @Test
    @DisplayName("перцентилі nearest-rank")
    void percentiles() {
        long[] nanos = new long[100];
        for (int i = 0; i < 100; i++) {
            nanos[i] = (i + 1) * 1_000_000L;
        }

        assertEquals(50.0, PerformanceBenchmarkMain.percentileMs(nanos, 50));
        assertEquals(95.0, PerformanceBenchmarkMain.percentileMs(nanos, 95));
        assertEquals(99.0, PerformanceBenchmarkMain.percentileMs(nanos, 99));
        assertEquals(7.0, PerformanceBenchmarkMain.percentileMs(new long[]{7_000_000L}, 99));
        assertEquals(0.0, PerformanceBenchmarkMain.percentileMs(new long[0], 50));
    }

    @Test
    @Timeout(10)
    @DisplayName("міні-бенчмарк: метрики заповнені та узгоджені")
    void smallBenchmarkRun() {
        List<TravelProvider> providers = List.of(
                new SimulatedTravelProvider("A", 5, 10, 0.15),
                new SimulatedTravelProvider("B", 5, 10, 0.15),
                new SimulatedTravelProvider("C", 5, 10, 0.15));
        PerformanceBenchmarkMain.Config config = new PerformanceBenchmarkMain.Config(200, 20, 10);

        PerformanceBenchmarkMain.Result result = PerformanceBenchmarkMain.benchmark(
                "Virtual Threads", () -> new VirtualThreadFlightHotelAggregator(providers), config);

        assertEquals("Virtual Threads", result.approach());
        assertEquals(200, result.requests());
        assertEquals(0, result.errors());
        assertTrue(result.throughput() > 0);
        assertTrue(result.p50Ms() <= result.p95Ms() && result.p95Ms() <= result.p99Ms());
        assertTrue(result.peakPlatformThreads() > 0);
        assertTrue(result.heapMb() > 0);
    }
}