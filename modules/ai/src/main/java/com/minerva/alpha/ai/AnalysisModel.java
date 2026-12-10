package com.minerva.alpha.ai;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.stereotype.Component;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.JsonValue;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.errors.AnthropicException;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.batches.BatchCreateParams;
import com.anthropic.models.messages.batches.MessageBatch;
import com.anthropic.models.messages.batches.MessageBatchIndividualResponse;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Calls Claude through the Anthropic SDK: one analysis now (a user is waiting), or many in a Message Batch (half
 * price, results within hours). Structured output keeps the answer to {@link AnalysisContent}'s fields; effort is low
 * because the task is a short summary of figures already computed.
 */
@Component
@ConditionalOnBooleanProperty("minerva-alpha.ai.enabled")
class AnalysisModel {

    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;

    private final AnthropicClient client;
    private final AiProperties properties;
    private final JsonMapper json;

    AnalysisModel(AnthropicClient client, AiProperties properties, JsonMapper json) {
        this.client = client;
        this.properties = properties;
        this.json = json;
    }

    /** An analysis and what it cost in tokens. */
    record Result(AnalysisContent content, long inputTokens, long outputTokens) {
    }

    /** The model answered but not with a usable analysis (refused, cut off, or invalid JSON). */
    static class Unusable extends RuntimeException {

        final boolean refused;

        Unusable(String message, boolean refused) {
            super(message);
            this.refused = refused;
        }
    }

    /** One analysis now. Throws {@link Unusable}, or {@link AnthropicException} when the API can't be reached. */
    Result analyze(AnalysisInput input) {
        Message message = client.messages().create(MessageCreateParams.builder()
                .model(properties.model())
                .maxTokens(properties.maxTokens())
                .system(AnalysisPrompt.SYSTEM)
                .outputConfig(outputConfig())
                .addUserMessage(AnalysisPrompt.userMessage(input))
                .build());
        return result(message);
    }

    /** Sends one batch for {@code inputs}; returns Anthropic's batch id. */
    String submit(List<AnalysisInput> inputs) {
        BatchCreateParams.Builder batch = BatchCreateParams.builder();
        for (AnalysisInput input : inputs) {
            batch.addRequest(BatchCreateParams.Request.builder()
                    .customId(customId(input.score().ticker(), input.score().asOfDate()))
                    .params(BatchCreateParams.Request.Params.builder()
                            .model(properties.model())
                            .maxTokens(properties.maxTokens())
                            .system(AnalysisPrompt.SYSTEM)
                            .outputConfig(outputConfig())
                            .addUserMessage(AnalysisPrompt.userMessage(input))
                            .build())
                    .build());
        }
        return client.messages().batches().create(batch.build()).id();
    }

    /** Whether the batch has finished processing (its results can be read). */
    boolean ended(String batchId) {
        return client.messages().batches().retrieve(batchId).processingStatus()
                .equals(MessageBatch.ProcessingStatus.ENDED);
    }

    /** One batch result: the analysis, or why there's none ({@code result} null). */
    record BatchItem(String ticker, LocalDate asOfDate, Result result, String failure, boolean refused) {
    }

    /** Reads a finished batch's results (in any order). */
    void results(String batchId, Consumer<BatchItem> each) {
        try (StreamResponse<MessageBatchIndividualResponse> results =
                client.messages().batches().resultsStreaming(batchId)) {
            results.stream().forEach(response -> each.accept(item(response)));
        }
    }

    private BatchItem item(MessageBatchIndividualResponse response) {
        String id = response.customId();
        String ticker = tickerOf(id);
        LocalDate date = dateOf(id);
        var result = response.result();
        if (result.succeeded().isPresent()) {
            try {
                return new BatchItem(ticker, date, result(result.succeeded().get().message()), null, false);
            } catch (Unusable e) {
                return new BatchItem(ticker, date, null, e.getMessage(), e.refused);
            }
        }
        String failure = result.errored().map(e -> "errored")
                .or(() -> result.canceled().map(c -> "canceled"))
                .or(() -> result.expired().map(e -> "expired"))
                .orElse("unknown result");
        return new BatchItem(ticker, date, null, failure, false);
    }

    private Result result(Message message) {
        StopReason stop = message.stopReason().orElse(null);
        if (StopReason.REFUSAL.equals(stop)) {
            throw new Unusable("The model declined to write this analysis", true);
        }
        if (!StopReason.END_TURN.equals(stop)) {
            throw new Unusable("The analysis stopped early (" + stop + ")", false);
        }
        String text = message.content().stream()
                .flatMap(block -> block.text().stream())
                .map(t -> t.text())
                .collect(Collectors.joining());
        AnalysisContent content;
        try {
            content = json.readValue(text, AnalysisContent.class).cleaned();
        } catch (JacksonException | IllegalArgumentException e) {
            throw new Unusable("The analysis wasn't valid: " + e.getMessage(), false);
        }
        return new Result(content, message.usage().inputTokens(), message.usage().outputTokens());
    }

    private static OutputConfig outputConfig() {
        return OutputConfig.builder()
                .effort(OutputConfig.Effort.LOW)
                .format(JsonOutputFormat.builder()
                        .schema(JsonOutputFormat.Schema.builder()
                                .putAllAdditionalProperties(AnalysisPrompt.SCHEMA.entrySet().stream()
                                        .collect(Collectors.toMap(e -> e.getKey(),
                                                e -> JsonValue.from(e.getValue()))))
                                .build())
                        .build())
                .build();
    }

    /**
     * Batch ids allow only letters, digits, {@code _} and {@code -}, and tickers have dots (BRK.B), so the ticker goes
     * in hex: {@code <hex ticker>-<yyyymmdd>}.
     */
    static String customId(String ticker, LocalDate asOfDate) {
        return HexFormat.of().formatHex(ticker.getBytes(StandardCharsets.UTF_8)) + "-" + asOfDate.format(DAY);
    }

    static String tickerOf(String customId) {
        return new String(HexFormat.of().parseHex(customId.substring(0, customId.indexOf('-'))),
                StandardCharsets.UTF_8);
    }

    static LocalDate dateOf(String customId) {
        return LocalDate.parse(customId.substring(customId.indexOf('-') + 1), DAY);
    }
}
