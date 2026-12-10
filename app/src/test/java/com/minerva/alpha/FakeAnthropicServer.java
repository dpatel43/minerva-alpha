package com.minerva.alpha;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Imitates Anthropic's Messages API (POST /v1/messages) and Message Batches API (create, retrieve, results) for tests.
 * Each answer is a valid analysis naming the ticker from the request ("Ticker: X"). Request bodies are recorded.
 */
final class FakeAnthropicServer {

    private static final Pattern TICKER = Pattern.compile("Ticker: ([A-Z0-9.]+)");
    private static final Pattern CUSTOM_ID = Pattern.compile("\"custom_id\"\\s*:\\s*\"([^\"]+)\"");

    record Request(String method, String path, String authorization, String body) {
    }

    private final HttpServer server;
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final Map<String, List<String>> batches = new ConcurrentHashMap<>();
    private final Set<String> endedBatches = ConcurrentHashMap.newKeySet();
    private final AtomicInteger ids = new AtomicInteger();
    private volatile int status = 200;
    private volatile String stopReason = "end_turn";

    private FakeAnthropicServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", this::handle);
        server.start();
    }

    static FakeAnthropicServer start() {
        try {
            return new FakeAnthropicServer();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    void reset() {
        requests.clear();
        batches.clear();
        endedBatches.clear();
        status = 200;
        stopReason = "end_turn";
    }

    /** Every request fails with this HTTP status (400: not retried by the SDK). */
    void failWith(int status) {
        this.status = status;
    }

    /** Messages stop for this reason, e.g. {@code refusal} or {@code max_tokens}. */
    void stopWith(String stopReason) {
        this.stopReason = stopReason;
    }

    /** Batches report {@code ended} from now on. */
    void finishBatches() {
        endedBatches.addAll(batches.keySet());
    }

    List<Request> requests() {
        return List.copyOf(requests);
    }

    List<Request> messageRequests() {
        return requests.stream().filter(r -> r.method().equals("POST") && r.path().equals("/v1/messages")).toList();
    }

    /** The custom ids of every request in every batch created so far. */
    List<String> batchedIds() {
        List<String> all = new ArrayList<>();
        batches.values().forEach(all::addAll);
        return all;
    }

    static String analysisJson(String ticker) {
        return """
                {"summary": "%s scores well on trend and momentum.", "strengths": ["Rising trend", " ", "Strong momentum"],
                 "risks": ["Rich valuation"], "newsTakeaways": []}""".formatted(ticker);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        requests.add(new Request(method, path, exchange.getRequestHeaders().getFirst("Authorization"), body));
        if (status != 200) {
            send(exchange, status, """
                    {"type": "error", "error": {"type": "invalid_request_error", "message": "test failure"}}""");
            return;
        }
        if (method.equals("POST") && path.equals("/v1/messages")) {
            Matcher m = TICKER.matcher(body);
            send(exchange, 200, message(m.find() ? m.group(1) : "UNKNOWN"));
        } else if (method.equals("POST") && path.equals("/v1/messages/batches")) {
            String id = "msgbatch_test_" + ids.incrementAndGet();
            List<String> customIds = new ArrayList<>();
            Matcher m = CUSTOM_ID.matcher(body);
            while (m.find()) {
                customIds.add(m.group(1));
            }
            batches.put(id, customIds);
            send(exchange, 200, batch(id));
        } else if (method.equals("GET") && path.endsWith("/results")) {
            String id = path.substring("/v1/messages/batches/".length(), path.length() - "/results".length());
            StringBuilder lines = new StringBuilder();
            for (String customId : batches.getOrDefault(id, List.of())) {
                String ticker = new String(java.util.HexFormat.of().parseHex(customId.substring(0,
                        customId.indexOf('-'))), StandardCharsets.UTF_8);
                lines.append("{\"custom_id\": \"").append(customId).append("\", \"result\": {\"type\": \"succeeded\", ")
                        .append("\"message\": ").append(message(ticker).replace('\n', ' ')).append("}}\n");
            }
            exchange.getResponseHeaders().add("Content-Type", "application/binary");
            byte[] bytes = lines.toString().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        } else if (method.equals("GET") && path.startsWith("/v1/messages/batches/")) {
            send(exchange, 200, batch(path.substring("/v1/messages/batches/".length())));
        } else {
            send(exchange, 404, "{\"type\": \"error\", \"error\": {\"type\": \"not_found_error\", \"message\": \"?\"}}");
        }
    }

    private String message(String ticker) {
        String text = analysisJson(ticker).replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
        return """
                {"id": "msg_test", "type": "message", "role": "assistant", "model": "claude-haiku-5-5",
                 "content": [{"type": "text", "text": "%s"}], "stop_reason": "%s", "stop_sequence": null,
                 "usage": {"input_tokens": 1200, "output_tokens": 300, "cache_creation_input_tokens": 0,
                           "cache_read_input_tokens": 0}}""".formatted(text, stopReason);
    }

    private String batch(String id) {
        boolean ended = endedBatches.contains(id);
        int n = batches.getOrDefault(id, List.of()).size();
        return """
                {"id": "%s", "type": "message_batch", "processing_status": "%s",
                 "request_counts": {"processing": %d, "succeeded": %d, "errored": 0, "canceled": 0, "expired": 0},
                 "created_at": "2026-12-10T20:00:00Z", "expires_at": "2026-12-11T20:00:00Z", "archived_at": null,
                 "cancel_initiated_at": null, "ended_at": %s, "results_url": %s}""".formatted(
                id, ended ? "ended" : "in_progress", ended ? 0 : n, ended ? n : 0,
                ended ? "\"2026-12-10T20:30:00Z\"" : "null",
                ended ? "\"" + baseUrl() + "/v1/messages/batches/" + id + "/results\"" : "null");
    }

    private static void send(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
