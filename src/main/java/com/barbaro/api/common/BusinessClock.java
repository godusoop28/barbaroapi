package com.barbaro.api.common;

import com.barbaro.api.config.AppProperties;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/** Fechas de negocio en la zona horaria comercial (America/Mexico_City). */
@Component
public class BusinessClock {
    private final Clock clock;
    private final ZoneId zone;

    public BusinessClock(Clock clock, AppProperties props) {
        this.clock = clock;
        this.zone = ZoneId.of(props.timezone() == null ? "America/Mexico_City" : props.timezone());
    }

    public LocalDate today() { return LocalDate.now(clock.withZone(zone)); }

    public Instant now() { return clock.instant(); }

    public ZoneId zone() { return zone; }

    public Instant startOfDay(LocalDate date) { return date.atStartOfDay(zone).toInstant(); }
}
