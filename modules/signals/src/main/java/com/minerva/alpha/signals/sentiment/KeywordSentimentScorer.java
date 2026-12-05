package com.minerva.alpha.signals.sentiment;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Basic news sentiment from our own list of finance phrases. Phase 4's AI analysis replaces it. A phrase preceded
 * within three words by a negation ("not", "no", ...) counts the other way. Headlines count twice as much as summaries.
 */
public final class KeywordSentimentScorer {

    private static final List<String> POSITIVE = List.of(
            "beat", "beats", "beat estimates", "beats estimates", "tops estimates", "topped estimates",
            "exceeds expectations", "exceeded expectations", "record revenue", "record profit", "record sales",
            "record high", "all-time high", "raises guidance", "raised guidance", "raises outlook", "raised outlook",
            "boosts guidance", "upgrade", "upgrades", "upgraded", "outperform", "overweight", "buy rating",
            "price target raised", "raises price target", "raised price target", "strong demand", "surge", "surges",
            "soar", "soars", "jumps", "rally", "rallies", "gains", "growth accelerates", "expands", "expansion",
            "partnership", "partners with", "wins contract", "awarded contract", "new contract", "approval",
            "approved", "fda approval", "launches", "breakthrough", "buyback", "share repurchase",
            "dividend increase", "raises dividend", "profit rises", "profit jumps", "revenue rises",
            "revenue jumps", "margin expansion", "beats on revenue", "strong quarter", "bullish", "momentum",
            "acquires", "accretive", "milestone", "record deliveries", "market share gains", "tailwind");

    private static final List<String> NEGATIVE = List.of(
            "miss", "misses", "missed", "misses estimates", "missed estimates", "falls short", "below expectations",
            "cuts guidance", "cut guidance", "lowers guidance", "lowered guidance", "lowers outlook",
            "lowered outlook", "warns", "warning", "profit warning", "downgrade", "downgrades", "downgraded",
            "underperform", "underweight", "sell rating", "price target cut", "cuts price target",
            "lowered price target", "weak demand", "plunge", "plunges", "tumble", "tumbles", "slump", "slumps",
            "sinks", "drops", "falls", "selloff", "sell-off", "lawsuit", "sued", "sues", "class action",
            "investigation", "probe", "subpoena", "sec charges", "fraud", "recall", "recalls", "layoffs",
            "job cuts", "cuts jobs", "restructuring", "bankruptcy", "chapter 11", "default", "delisting",
            "dividend cut", "suspends dividend", "loss widens", "net loss", "revenue declines", "revenue falls",
            "margin pressure", "headwind", "headwinds", "bearish", "short seller", "data breach", "outage",
            "rejected", "rejection", "halted", "resigns", "steps down", "antitrust", "fine", "fined", "tariff");

    private static final Set<String> NEGATIONS = Set.of("not", "no", "never", "without", "fails", "failed");
    private static final Pattern NON_WORD = Pattern.compile("[^a-z0-9\\-]+");

    /** Sentiment of one article from −1 (negative) to +1 (positive); 0 when no phrase matches. */
    public double score(String headline, String summary) {
        double[] h = count(headline);
        double[] s = count(summary);
        double positive = 2 * h[0] + s[0];
        double negative = 2 * h[1] + s[1];
        double total = positive + negative;
        return total == 0 ? 0 : (positive - negative) / total;
    }

    /** [positive hits, negative hits]. Longer phrases are matched first, so "beats estimates" isn't also "beats". */
    private static double[] count(String text) {
        if (text == null || text.isBlank()) {
            return new double[] {0, 0};
        }
        String[] words = NON_WORD.split(text.toLowerCase(Locale.ROOT).strip());
        boolean[] used = new boolean[words.length];
        double[] hits = {0, 0};
        for (int length = 3; length >= 1; length--) {
            for (int i = 0; i + length <= words.length; i++) {
                if (anyUsed(used, i, length)) {
                    continue;
                }
                String phrase = String.join(" ", java.util.Arrays.copyOfRange(words, i, i + length));
                int polarity = POSITIVE.contains(phrase) ? 1 : NEGATIVE.contains(phrase) ? -1 : 0;
                if (polarity == 0) {
                    continue;
                }
                for (int j = i; j < i + length; j++) {
                    used[j] = true;
                }
                if (negated(words, i)) {
                    polarity = -polarity;
                }
                hits[polarity > 0 ? 0 : 1]++;
            }
        }
        return hits;
    }

    private static boolean anyUsed(boolean[] used, int from, int length) {
        for (int i = from; i < from + length; i++) {
            if (used[i]) {
                return true;
            }
        }
        return false;
    }

    private static boolean negated(String[] words, int index) {
        for (int i = Math.max(0, index - 3); i < index; i++) {
            if (NEGATIONS.contains(words[i])) {
                return true;
            }
        }
        return false;
    }
}
