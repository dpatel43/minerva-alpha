package com.minerva.alpha;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Imitates Expo's push API (POST /--/api/v2/push/send) for tests. By default every message gets an "ok" ticket; a
 * test can answer per token instead, or fail the whole request.
 */
final class FakeExpoPushServer {

    private static final Pattern TO = Pattern.compile("\"to\"\\s*:\\s*\"([^\"]+)\"");

    private final HttpServer server;
    private final List<String> bodies = new CopyOnWriteArrayList<>();
    private volatile Function<String, String> ticketForToken = token -> ok();
    private volatile int status = 200;

    private FakeExpoPushServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/--/api/v2/push/send", this::handle);
        server.start();
    }

    static FakeExpoPushServer start() {
        try {
            return new FakeExpoPushServer();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    void reset() {
        bodies.clear();
        ticketForToken = token -> ok();
        status = 200;
    }

    /** The JSON ticket for each token, e.g. {@link #ok()} or {@link #deviceNotRegistered()}. */
    void answer(Function<String, String> ticketForToken) {
        this.ticketForToken = ticketForToken;
    }

    void failWith(int status) {
        this.status = status;
    }

    List<String> requestBodies() {
        return List.copyOf(bodies);
    }

    static String ok() {
        return "{\"status\":\"ok\",\"id\":\"ticket-1\"}";
    }

    static String deviceNotRegistered() {
        return "{\"status\":\"error\",\"message\":\"not a registered push token\","
                + "\"details\":{\"error\":\"DeviceNotRegistered\"}}";
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        bodies.add(body);
        String response;
        if (status != 200) {
            response = "{\"errors\":[{\"code\":\"INTERNAL\",\"message\":\"failed\"}]}";
        } else {
            StringBuilder tickets = new StringBuilder();
            Matcher m = TO.matcher(body);
            while (m.find()) {
                tickets.append(tickets.isEmpty() ? "" : ",").append(ticketForToken.apply(m.group(1)));
            }
            response = "{\"data\":[" + tickets + "]}";
        }
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
