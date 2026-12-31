package com.enterprise.itsm.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class MutableClock extends Clock {

    private final AtomicReference<Instant> current;
    private final ZoneId zone;

    public MutableClock(Instant initial, ZoneId zone) {
        this.current = new AtomicReference<>(initial.truncatedTo(ChronoUnit.MICROS));
        this.zone = zone;
    }

    public static MutableClock utc(Instant initial) {
        return new MutableClock(initial, ZoneOffset.UTC);
    }

    public void setInstant(Instant instant) {
        current.set(instant.truncatedTo(ChronoUnit.MICROS));
    }

    public void advance(Duration duration) {
        current.updateAndGet(now -> now.plus(duration).truncatedTo(ChronoUnit.MICROS));
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return new MutableClock(current.get(), zone);
    }

    @Override
    public Instant instant() {
        return current.get();
    }
}
