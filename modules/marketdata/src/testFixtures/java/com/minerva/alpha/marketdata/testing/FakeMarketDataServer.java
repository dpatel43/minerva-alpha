package com.minerva.alpha.marketdata.testing;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A local HTTP server that imitates the Massive and Finnhub APIs for tests, so no real API calls or keys are needed.
 * Stub a path (without query string) with one or more responses; they are served in order and the last one repeats.
 * A stub path ending in {@code *} matches every path that starts with the rest. Unstubbed paths return 404.
 */
public final class FakeMarketDataServer {

    private final HttpServer server;
    private final Map<String, Deque<Response>> stubs = new ConcurrentHashMap<>();
    private final List<Request> requests = new CopyOnWriteArrayList<>();

    private FakeMarketDataServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    public static FakeMarketDataServer start() {
        try {
            return new FakeMarketDataServer();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public FakeMarketDataServer stub(String path, String json) {
        return stub(path, new Response(200, json));
    }

    public FakeMarketDataServer stub(String path, Response... responses) {
        stubs.put(path, new ArrayDeque<>(List.of(responses)));
        return this;
    }

    public void reset() {
        stubs.clear();
        requests.clear();
    }

    public List<Request> requests() {
        return List.copyOf(requests);
    }

    public long requestCount(String path) {
        return requests.stream().filter(r -> r.path().equals(path)).count();
    }

    public long requestCountStartingWith(String prefix) {
        return requests.stream().filter(r -> r.path().startsWith(prefix)).count();
    }

    public void stop() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        requests.add(new Request(path, exchange.getRequestURI().getRawQuery(),
                exchange.getRequestHeaders().getFirst("Authorization"),
                exchange.getRequestHeaders().getFirst("X-Finnhub-Token")));
        Response response = next(path);
        byte[] body = response.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(response.status(), body.length == 0 ? -1 : body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private Response next(String path) {
        Deque<Response> queue = stubs.get(path);
        if (queue == null) {
            queue = stubs.entrySet().stream()
                    .filter(e -> e.getKey().endsWith("*") && path.startsWith(e.getKey().substring(0, e.getKey().length() - 1)))
                    .map(Map.Entry::getValue)
                    .findFirst().orElse(null);
        }
        if (queue == null) {
            return new Response(404, "{\"status\":\"NOT_FOUND\"}");
        }
        synchronized (queue) {
            return queue.size() > 1 ? queue.poll() : queue.peek();
        }
    }

    public record Response(int status, String body) {
    }

    public record Request(String path, String query, String authorization, String finnhubToken) {
    }

    // ---- Response builders in the providers' formats

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    /** Massive /v3/reference/tickers page; {@code nextCursor} may be null. */
    public static String massiveTickers(String nextUrl, String... tickers) {
        StringBuilder results = new StringBuilder();
        for (String t : tickers) {
            if (!results.isEmpty()) {
                results.append(',');
            }
            results.append("""
                    {"ticker":"%s","name":"%s Inc.","market":"stocks","locale":"us","primary_exchange":"XNAS",\
                    "type":"CS","active":true,"currency_name":"usd"}""".formatted(t, t));
        }
        String next = nextUrl == null ? "" : ",\"next_url\":\"" + nextUrl + "\"";
        return "{\"status\":\"OK\",\"results\":[" + results + "]" + next + "}";
    }

    /** A Massive aggregate bar; {@code ticker} non-null for grouped (whole market) responses. */
    public static String massiveBar(String ticker, LocalDate date, double close) {
        long millis = date.atStartOfDay(NEW_YORK).toInstant().toEpochMilli();
        String t = ticker == null ? "" : "\"T\":\"" + ticker + "\",";
        return "{%s\"o\":%s,\"h\":%s,\"l\":%s,\"c\":%s,\"v\":1234567.0,\"vw\":%s,\"t\":%d,\"n\":100}"
                .formatted(t, close - 1, close + 1, close - 2, close, close, millis);
    }

    public static String massiveAggregates(String... bars) {
        return "{\"status\":\"OK\",\"resultsCount\":" + bars.length + ",\"results\":[" + String.join(",", bars) + "]}";
    }

    public static String finnhubQuote(double price) {
        return "{\"c\":%s,\"d\":1.5,\"dp\":0.8,\"h\":%s,\"l\":%s,\"o\":%s,\"pc\":%s,\"t\":1733000000}"
                .formatted(price, price + 2, price - 2, price - 1, price - 1.5);
    }

    public static String finnhubProfile(String ticker) {
        return """
                {"country":"US","currency":"USD","exchange":"NASDAQ NMS - GLOBAL MARKET","finnhubIndustry":"Technology",\
                "ipo":"1980-12-12","logo":"https://example.com/%s.png","marketCapitalization":3500000.5,\
                "name":"%s Inc","shareOutstanding":15000.25,"ticker":"%s","weburl":"https://example.com/"}"""
                .formatted(ticker, ticker, ticker);
    }

    public static String finnhubMetrics() {
        return """
                {"metric":{"peTTM":35.2,"psTTM":9.1,"pbQuarterly":50.3,"epsTTM":6.5,"revenueGrowthTTMYoy":4.2,\
                "grossMarginTTM":46.1,"netProfitMarginTTM":24.0,"roeTTM":150.2,"totalDebt/totalEquityQuarterly":1.8,\
                "currentDividendYieldTTM":0.45,"beta":1.2,"52WeekHigh":260.1,"52WeekLow":165.0,"marketCap":"x"},\
                "series":{},"symbol":"AAPL"}""";
    }

    /** Finnhub /company-news with articles {@code ids}. */
    public static String finnhubNews(long... ids) {
        StringBuilder items = new StringBuilder();
        for (long id : ids) {
            if (!items.isEmpty()) {
                items.append(',');
            }
            items.append("""
                    {"category":"company","datetime":%d,"headline":"Headline %d","id":%d,\
                    "image":"","related":"AAPL","source":"Example News","summary":"Summary %d",\
                    "url":"https://example.com/news/%d"}""".formatted(1733000000L + id, id, id, id, id));
        }
        return "[" + items + "]";
    }
}
