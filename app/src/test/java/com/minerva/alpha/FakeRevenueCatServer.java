package com.minerva.alpha;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Imitates RevenueCat's v1 customer API (GET /v1/subscribers/{app_user_id}) for tests. A customer with no
 * entitlements unless a test sets one; every request's path and Authorization header are recorded.
 */
final class FakeRevenueCatServer {

    record Request(String path, String authorization) {
    }

    private final HttpServer server;
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final Map<String, String> entitlementsByUser = new ConcurrentHashMap<>();
    private volatile int status = 200;

    private FakeRevenueCatServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/subscribers/", this::handle);
        server.start();
    }

    static FakeRevenueCatServer start() {
        try {
            return new FakeRevenueCatServer();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    void reset() {
        requests.clear();
        entitlementsByUser.clear();
        status = 200;
    }

    /** The user's one entitlement (a subscription product {@code product}), expiring at {@code expires}. */
    void entitlement(String userId, String entitlement, String product, Instant expires, boolean sandbox) {
        entitlementsByUser.put(userId, """
                "entitlements": {"%s": {"expires_date": "%s", "grace_period_expires_date": null,
                  "product_identifier": "%s", "purchase_date": "2026-11-01T00:00:00Z"}},
                "subscriptions": {"%s": {"is_sandbox": %s, "store": "app_store", "expires_date": "%s",
                  "unsubscribe_detected_at": null, "billing_issues_detected_at": null}},
                """.formatted(entitlement, expires, product, product, sandbox, expires));
    }

    void failWith(int status) {
        this.status = status;
    }

    List<Request> requests() {
        return List.copyOf(requests);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        requests.add(new Request(path, exchange.getRequestHeaders().getFirst("Authorization")));
        String userId = path.substring("/v1/subscribers/".length());
        String response = status != 200
                ? "{\"code\":7225,\"message\":\"failed\"}"
                : """
                {"request_date": "2026-12-09T12:00:00Z", "request_date_ms": 1796817600000,
                 "subscriber": {%s "first_seen": "2026-11-01T00:00:00Z", "management_url": null,
                   "non_subscriptions": {}, "original_app_user_id": "%s", "other_purchases": {}}}
                """.formatted(entitlementsByUser.getOrDefault(userId, "\"entitlements\": {}, \"subscriptions\": {},"),
                        userId);
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
