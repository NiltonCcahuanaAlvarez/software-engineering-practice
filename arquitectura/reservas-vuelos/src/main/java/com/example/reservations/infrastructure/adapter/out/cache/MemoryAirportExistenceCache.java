package com.example.reservations.infrastructure.adapter.out.cache;

import java.time.*;
import java.util.*;

public final class MemoryAirportExistenceCache implements AirportExistenceCache {
    private record Entry(boolean exists, Instant expires) {}
    private final Map<String, Entry> values = new LinkedHashMap<>(16, .75f, true);
    private final Clock clock;
    private final Duration positiveTtl, negativeTtl;
    private final int capacity;
    private long evictions;
    public MemoryAirportExistenceCache(Clock clock, Duration positiveTtl, Duration negativeTtl, int capacity) {
        this.clock = Objects.requireNonNull(clock);
        this.positiveTtl = Objects.requireNonNull(positiveTtl);
        this.negativeTtl = Objects.requireNonNull(negativeTtl);
        if (positiveTtl.toMillis() < 1 || negativeTtl.toMillis() < 1 || capacity < 1)
            throw new IllegalArgumentException("Límites de caché inválidos");
        this.capacity = capacity;
    }
    private void expire() {
        Instant now = clock.instant();
        int before = values.size();
        values.values().removeIf(e -> !now.isBefore(e.expires()));
        evictions += before - values.size();
    }
    @Override public synchronized Optional<Boolean> get(String code) {
        AirportExistenceCache.validateCode(code);
        Entry entry = values.get(code);
        if (entry != null && !clock.instant().isBefore(entry.expires())) {
            values.remove(code); evictions++; return Optional.empty();
        }
        return entry == null ? Optional.empty() : Optional.of(entry.exists());
    }
    @Override public synchronized void put(String code, boolean exists) {
        AirportExistenceCache.validateCode(code); expire();
        values.put(code, new Entry(exists, clock.instant().plus(exists ? positiveTtl : negativeTtl)));
        if (values.size() > capacity) { values.remove(values.keySet().iterator().next()); evictions++; }
    }
    @Override public synchronized void invalidate(String code) { AirportExistenceCache.validateCode(code); values.remove(code); }
    @Override public synchronized long size() { expire(); return values.size(); }
    @Override public synchronized long evictions() { return evictions; }
}
