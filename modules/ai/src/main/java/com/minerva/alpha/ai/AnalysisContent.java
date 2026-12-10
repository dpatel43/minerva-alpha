package com.minerva.alpha.ai;

import java.util.List;
import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * What the model writes about a stock: a short summary and up to three points each on what lifts the score, what
 * holds it back, and what the recent news is about. {@link #cleaned()} enforces the limits the prompt asks for, so a
 * long or malformed answer can't reach the app as it is.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AnalysisContent(String summary, List<String> strengths, List<String> risks, List<String> newsTakeaways) {

    static final int MAX_POINTS = 3;
    static final int MAX_POINT_LENGTH = 300;
    static final int MAX_SUMMARY_LENGTH = 900;

    /** Trimmed, blank points dropped, at most three points of bounded length; throws if there's no summary. */
    AnalysisContent cleaned() {
        String text = summary == null ? "" : summary.strip();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("The analysis has no summary");
        }
        return new AnalysisContent(cut(text, MAX_SUMMARY_LENGTH), points(strengths), points(risks),
                points(newsTakeaways));
    }

    private static List<String> points(List<String> points) {
        if (points == null) {
            return List.of();
        }
        return points.stream()
                .filter(Objects::nonNull)
                .map(String::strip)
                .filter(p -> !p.isEmpty())
                .limit(MAX_POINTS)
                .map(p -> cut(p, MAX_POINT_LENGTH))
                .toList();
    }

    private static String cut(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 1).stripTrailing() + "…";
    }
}
