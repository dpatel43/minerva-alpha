package com.minerva.alpha.alerts;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Expo's push service (https://docs.expo.dev/push-notifications/sending-notifications/): one POST of up to 100
 * messages, answered with one ticket per message in the same order. Expo forwards to Apple (APNs) and Google (FCM)
 * with the credentials stored in the Expo project.
 */
@Component
class ExpoPushClient {

    static final int MAX_MESSAGES = 100;
    static final String DEVICE_NOT_REGISTERED = "DeviceNotRegistered";

    private final RestClient rest;

    ExpoPushClient(RestClient.Builder builder, AlertProperties properties) {
        RestClient.Builder b = builder.clone()
                .baseUrl(properties.push().baseUrl().toString())
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE);
        String token = properties.push().accessToken();
        if (token != null && !token.isBlank()) {
            b.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        this.rest = b.build();
    }

    /** Sends the messages; throws on a request-level failure (network, 4xx/5xx). */
    List<Ticket> send(List<Message> messages) {
        if (messages.size() > MAX_MESSAGES) {
            throw new IllegalArgumentException("At most " + MAX_MESSAGES + " messages per request");
        }
        Response response = rest.post()
                .uri("/--/api/v2/push/send")
                .contentType(MediaType.APPLICATION_JSON)
                .body(messages)
                .retrieve()
                .body(Response.class);
        if (response == null || response.data() == null || response.data().size() != messages.size()) {
            throw new IllegalStateException("Expo answered with %s tickets for %d messages".formatted(
                    response == null || response.data() == null ? "no" : response.data().size(), messages.size()));
        }
        return response.data();
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Message(String to, String title, String body, Map<String, String> data, String sound, String priority) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Ticket(String status, String id, String message, Map<String, Object> details) {

        boolean ok() {
            return "ok".equals(status);
        }

        String error() {
            return details == null ? null : String.valueOf(details.get("error"));
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Response(List<Ticket> data) {
    }
}
