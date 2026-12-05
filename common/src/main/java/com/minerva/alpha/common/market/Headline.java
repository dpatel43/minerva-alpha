package com.minerva.alpha.common.market;

import java.time.Instant;

/** A stored news article's text, for sentiment scoring. {@code summary} may be null. */
public record Headline(long id, String headline, String summary, Instant publishedAt) {
}
