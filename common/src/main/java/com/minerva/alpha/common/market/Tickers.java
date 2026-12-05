package com.minerva.alpha.common.market;

import java.util.Locale;
import java.util.regex.Pattern;

import com.minerva.alpha.common.error.InvalidRequestException;

/** Ticker symbol rules shared by every module: upper case, letters, digits, '.' and '-', at most 16 characters. */
public final class Tickers {

    private static final Pattern VALID = Pattern.compile("[A-Z0-9][A-Z0-9.\\-]{0,15}");

    private Tickers() {
    }

    /** Trims and upper-cases {@code raw}; throws {@link InvalidRequestException} if it isn't a valid ticker. */
    public static String normalize(String raw) {
        String ticker = raw == null ? "" : raw.strip().toUpperCase(Locale.ROOT);
        if (!VALID.matcher(ticker).matches()) {
            throw new InvalidRequestException("Invalid ticker: " + raw);
        }
        return ticker;
    }
}
