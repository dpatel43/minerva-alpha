package com.minerva.alpha.marketdata;

import java.time.Clock;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.minerva.alpha.common.event.market.SymbolTracked;
import com.minerva.alpha.common.market.SymbolCatalog;
import com.minerva.alpha.marketdata.store.SymbolStore;

@Service
class SymbolCatalogService implements SymbolCatalog {

    private final SymbolStore symbols;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    SymbolCatalogService(SymbolStore symbols, ApplicationEventPublisher events, Clock clock) {
        this.symbols = symbols;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean exists(String ticker) {
        return symbols.existsActive(ticker);
    }

    @Override
    @Transactional
    public void track(String ticker) {
        if (symbols.markTracked(ticker, clock.instant())) {
            events.publishEvent(new SymbolTracked(ticker));
        }
    }
}
