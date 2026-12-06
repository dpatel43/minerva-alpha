package com.minerva.alpha.marketdata.provider;

/** Who is waiting for a provider call. */
public enum CallPriority {

    /** A user is waiting (the app's quote request): may use the whole limit, waits briefly. */
    INTERACTIVE,

    /** A background job (backfill, fundamentals, news, live alert checks): limited to its share, may wait longer. */
    BACKGROUND
}
