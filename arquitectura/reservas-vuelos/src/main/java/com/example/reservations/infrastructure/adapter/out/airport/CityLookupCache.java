package com.example.reservations.infrastructure.adapter.out.airport;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.Optional;

/** Caché local acotada, TTL desde la respuesta, sin extenderlo al leer o ante fallos. */
public final class CityLookupCache {
    private record Entry(boolean exists, Instant expiresAt) {}
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();
    private final Clock clock;
    private final Duration ttl;
    private final int capacity;

    public CityLookupCache(Clock clock, Duration ttl, int capacity) {
        this.clock = Objects.requireNonNull(clock);
        this.ttl = Objects.requireNonNull(ttl);
        if (ttl.isNegative() || ttl.isZero() || capacity < 1) throw new IllegalArgumentException("Caché inválida");
        this.capacity = capacity;
    }
    public synchronized Optional<Boolean> get(String code) {
        Entry entry = entries.get(code);
        if (entry == null) return Optional.empty();
        if (!clock.instant().isBefore(entry.expiresAt())) {
            entries.remove(code);
            return Optional.empty();
        }
        return Optional.of(entry.exists());
    }
    public synchronized void put(String code, boolean exists) {
        entries.remove(code);
        entries.put(code, new Entry(exists, clock.instant().plus(ttl)));
        if (entries.size() > capacity) entries.remove(entries.keySet().iterator().next());
    }
}
