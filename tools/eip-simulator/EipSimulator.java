import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * EIP 设备模拟器和压测工具（2026-11-25 第一版，架构文档第 6.3、6.6 节）。
 * <p>
 * 按产线配置（工序顺序、每道工序的设备）生成电芯条码，让每颗电芯依次在每道工序进站、出站，
 * 按给定的节拍（PPM）和产线数量发请求，最后报告吞吐量和时延（p50 / p95 / p99 / 最大）。
 * 不依赖任何库，JDK 25 直接运行源文件：
 * <pre>
 * WISDYMES_EIP_TOKEN=... java tools/eip-simulator/EipSimulator.java \
 *     --config tools/eip-simulator/m1-assy.properties --ppm 50 --lines 1 --duration 60 --ng 1
 * </pre>
 * 参数：
 * <ul>
 *   <li>--ppm 每条线每分钟投入多少颗（默认 50）；--lines 模拟多少条线（共用配置里的设备，只放大请求量）；</li>
 *   <li>--duration 发多少秒（默认 60），--warmup 前多少秒不计入统计（默认 10）；</li>
 *   <li>--ng 每道有 NG 代码的工序出 NG 的百分比（默认 0）；NG 的电芯停在那里（等处置）；</li>
 *   <li>--dwell 每道工序进站到出站之间等多少毫秒（默认 0：只测 EIP，不模拟设备加工时间）；</li>
 *   <li>--prefix 条码前缀（默认 SIM + 时间），每次运行都是新条码。</li>
 * </ul>
 */
public class EipSimulator {

    record Op(String code, List<String> equipment, String ngCode) {
    }

    static final Map<String, List<Long>> LATENCIES = new ConcurrentHashMap<>();
    static final AtomicLong SENT = new AtomicLong();
    static final AtomicLong REJECTED = new AtomicLong();
    static final AtomicLong ERRORS = new AtomicLong();
    static final AtomicLong CELLS_DONE = new AtomicLong();
    static final AtomicLong CELLS_NG = new AtomicLong();
    static final Map<String, AtomicLong> REJECT_CODES = new ConcurrentHashMap<>();
    static volatile long measureFrom;

    public static void main(String[] args) throws Exception {
        Map<String, String> a = parse(args);
        Properties p = new Properties();
        try (var in = new InputStreamReader(new FileInputStream(a.getOrDefault("config", "m1-assy.properties")),
                StandardCharsets.UTF_8)) {
            p.load(in);
        }
        String url = a.getOrDefault("url", p.getProperty("url", "http://localhost:8095")) + "/eip/v1/events";
        String token = System.getenv("WISDYMES_EIP_TOKEN");
        if (token == null || token.isBlank()) {
            System.err.println("请设置环境变量 WISDYMES_EIP_TOKEN（和 eip 的配置一致）");
            System.exit(2);
        }
        String line = p.getProperty("line");
        List<Op> route = new ArrayList<>();
        for (String op : p.getProperty("route").split(",")) {
            op = op.strip();
            route.add(new Op(op, Arrays.stream(p.getProperty("equipment." + op).split(",")).map(String::strip).toList(),
                    p.getProperty("ngCode." + op)));
        }
        double ppm = Double.parseDouble(a.getOrDefault("ppm", "50"));
        int lines = Integer.parseInt(a.getOrDefault("lines", "1"));
        int duration = Integer.parseInt(a.getOrDefault("duration", "60"));
        int warmup = Integer.parseInt(a.getOrDefault("warmup", "10"));
        double ngPercent = Double.parseDouble(a.getOrDefault("ng", "0"));
        long dwell = Long.parseLong(a.getOrDefault("dwell", "0"));
        String prefix = a.getOrDefault("prefix", "SIM" + Instant.now().getEpochSecond());

        double cellsPerSecond = ppm * lines / 60.0;
        System.out.printf("产线 %s × %d，每条 %.0f PPM → 每秒投入 %.1f 颗，%d 道工序，约 %.0f 次请求/秒；发 %d 秒（前 %d 秒预热）%n",
                line, lines, ppm, cellsPerSecond, route.size(), cellsPerSecond * route.size() * 2, duration, warmup);

        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5)).executor(Executors.newVirtualThreadPerTaskExecutor()).build();
        ExecutorService cells = Executors.newVirtualThreadPerTaskExecutor();
        long start = System.nanoTime();
        measureFrom = start + TimeUnit.SECONDS.toNanos(warmup);
        long intervalNanos = (long) (1_000_000_000L / cellsPerSecond);
        long end = start + TimeUnit.SECONDS.toNanos(duration);
        long n = 0;
        for (long next = start; next < end; next += intervalNanos) {
            long wait = next - System.nanoTime();
            if (wait > 0) {
                TimeUnit.NANOSECONDS.sleep(wait);
            }
            long index = n++;
            String code = prefix + "-" + String.format("%07d", index);
            cells.submit(() -> runCell(http, url, token, line, route, code, index, ngPercent, dwell));
        }
        cells.shutdown();
        cells.awaitTermination(5, TimeUnit.MINUTES);
        double measured = (System.nanoTime() - measureFrom) / 1e9;
        report(n, measured, (System.nanoTime() - start) / 1e9);
    }

    static void runCell(HttpClient http, String url, String token, String line, List<Op> route, String code,
                        long index, double ngPercent, long dwell) {
        try {
            for (Op op : route) {
                String eq = op.equipment().get((int) (index % op.equipment().size()));
                if (!send(http, url, token, "IN", line, eq, "\"" + code + "\"")) {
                    return;
                }
                if (dwell > 0) {
                    Thread.sleep(dwell);
                }
                boolean ng = op.ngCode() != null && ThreadLocalRandom.current().nextDouble(100) < ngPercent;
                String unit = ng
                        ? "{\"code\":\"%s\",\"result\":\"NG\",\"ng_code\":\"%s\"}".formatted(code, op.ngCode())
                        : "{\"code\":\"%s\",\"result\":\"OK\",\"params\":{\"v\":%.3f}}".formatted(code,
                        ThreadLocalRandom.current().nextDouble(10));
                if (!send(http, url, token, "OUT", line, eq, unit)) {
                    return;
                }
                if (ng) {
                    CELLS_NG.incrementAndGet();
                    return;
                }
            }
            CELLS_DONE.incrementAndGet();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 发一个事件；返回在制品是否被接受 */
    static boolean send(HttpClient http, String url, String token, String type, String line, String equipment,
                        String unit) {
        String body = """
                {"event_id":"%s","source":"SIM","line_code":"%s","equipment_code":"%s","event_type":"%s",
                 "device_time":"%s","payload":{"units":[%s]}}""".formatted(UUID.randomUUID(), line, equipment, type,
                Instant.now(), unit);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json").header("X-EIP-Token", token)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        long t0 = System.nanoTime();
        try {
            HttpResponse<String> r = http.send(request, HttpResponse.BodyHandlers.ofString());
            long t = System.nanoTime() - t0;
            SENT.incrementAndGet();
            if (t0 >= measureFrom) {
                LATENCIES.computeIfAbsent(type, k -> Collections.synchronizedList(new ArrayList<>())).add(t);
            }
            if (r.statusCode() != 200) {
                ERRORS.incrementAndGet();
                return false;
            }
            if (r.body().contains("\"REJECTED\"")) {
                REJECTED.incrementAndGet();
                int i = r.body().indexOf("\"error_code\":\"");
                String c = i < 0 ? "?" : r.body().substring(i + 14, r.body().indexOf('"', i + 14));
                REJECT_CODES.computeIfAbsent(c, k -> new AtomicLong()).incrementAndGet();
                return false;
            }
            return true;
        } catch (Exception e) {
            ERRORS.incrementAndGet();
            REJECT_CODES.computeIfAbsent("EXCEPTION " + e.getClass().getSimpleName(), k -> new AtomicLong())
                    .incrementAndGet();
            return false;
        } catch (Throwable t) {
            ERRORS.incrementAndGet();
            return false;
        }
    }

    static void report(long cells, double measuredSeconds, double totalSeconds) {
        System.out.printf("%n投入 %d 颗：走完 %d，NG %d；请求 %d 次（%.1f 秒），被拒绝 %d，错误 %d%n", cells,
                CELLS_DONE.get(), CELLS_NG.get(), SENT.get(), totalSeconds, REJECTED.get(), ERRORS.get());
        REJECT_CODES.forEach((k, v) -> System.out.printf("  拒绝 / 错误 %s × %d%n", k, v.get()));
        System.out.printf("%n统计区间 %.1f 秒（去掉预热）%n", measuredSeconds);
        System.out.printf("%-6s %8s %9s %8s %8s %8s %8s %8s%n", "类型", "次数", "次/秒", "p50ms", "p95ms", "p99ms",
                "p99.9ms", "最大ms");
        List<Long> all = new ArrayList<>();
        Map<String, List<Long>> sorted = new HashMap<>(LATENCIES);
        for (String type : List.of("IN", "OUT")) {
            List<Long> l = sorted.getOrDefault(type, List.of());
            all.addAll(l);
            row(type, l, measuredSeconds);
        }
        row("合计", all, measuredSeconds);
    }

    static void row(String name, List<Long> values, double seconds) {
        long[] v = values.stream().mapToLong(Long::longValue).sorted().toArray();
        if (v.length == 0) {
            System.out.printf("%-6s %8d%n", name, 0);
            return;
        }
        System.out.printf("%-6s %8d %9.1f %8.1f %8.1f %8.1f %8.1f %8.1f%n", name, v.length, v.length / seconds,
                pct(v, 50), pct(v, 95), pct(v, 99), pct(v, 99.9), v[v.length - 1] / 1e6);
    }

    static double pct(long[] sorted, double p) {
        int i = (int) Math.ceil(p / 100.0 * sorted.length) - 1;
        return sorted[Math.max(0, Math.min(i, sorted.length - 1))] / 1e6;
    }

    static Map<String, String> parse(String[] args) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i + 1 < args.length; i += 2) {
            m.put(args[i].replaceFirst("^--", ""), args[i + 1]);
        }
        return m;
    }
}
