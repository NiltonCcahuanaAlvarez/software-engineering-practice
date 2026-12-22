package com.example.reservations.infrastructure.adapter.out.cache;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Dos claves por namespace: hash de booleanos y zset de vencimientos. Scripts atómicos y capacidad global. */
public final class RedisAirportExistenceCache implements AirportExistenceCache {
    private static final String SCRIPT = """
        local t = redis.call('TIME')
        local now = t[1] * 1000 + math.floor(t[2] / 1000)
        local expired = redis.call('ZRANGEBYSCORE', KEYS[2], '-inf', now)
        local evicted = #expired
        for _, code in ipairs(expired) do
          redis.call('HDEL', KEYS[1], code)
          redis.call('ZREM', KEYS[2], code)
        end
        -- Una expulsión independiente de uno de los índices convierte el conjunto en miss seguro.
        if redis.call('HLEN', KEYS[1]) ~= redis.call('ZCARD', KEYS[2]) then
          redis.call('DEL', KEYS[1], KEYS[2])
        end
        local result = ''
        if ARGV[1] == 'put' then
          redis.call('HSET', KEYS[1], ARGV[2], ARGV[3])
          redis.call('ZADD', KEYS[2], now + tonumber(ARGV[4]), ARGV[2])
          local extra = redis.call('ZCARD', KEYS[2]) - tonumber(ARGV[5])
          if extra > 0 then
            local victims = redis.call('ZRANGE', KEYS[2], 0, extra - 1)
            for _, code in ipairs(victims) do
              redis.call('HDEL', KEYS[1], code)
              redis.call('ZREM', KEYS[2], code)
              evicted = evicted + 1
            end
          end
          -- Liberación total después de un período sin actividad. No renueva el TTL lógico de las entradas.
          redis.call('PEXPIRE', KEYS[1], ARGV[6])
          redis.call('PEXPIRE', KEYS[2], ARGV[6])
        elseif ARGV[1] == 'invalidate' then
          redis.call('HDEL', KEYS[1], ARGV[2])
          redis.call('ZREM', KEYS[2], ARGV[2])
        else
          if redis.call('ZSCORE', KEYS[2], ARGV[2]) then
            result = redis.call('HGET', KEYS[1], ARGV[2]) or ''
          end
        end
        return {result, redis.call('ZCARD', KEYS[2]), evicted}
        """;
    private static final DefaultRedisScript<List> COMMAND = new DefaultRedisScript<>(SCRIPT, List.class);
    private final StringRedisTemplate redis;
    private final List<String> keys;
    private final long positiveMillis, negativeMillis, idleMillis;
    private final int capacity;
    private final AtomicLong size = new AtomicLong(), evictions = new AtomicLong();
    public RedisAirportExistenceCache(StringRedisTemplate redis, String namespace, Duration positive, Duration negative, int capacity) {
        if (!namespace.matches("[a-zA-Z0-9_-]{1,64}") || positive.toMillis() < 1 || negative.toMillis() < 1 || capacity < 1)
            throw new IllegalArgumentException("Configuración Redis inválida");
        this.redis = Objects.requireNonNull(redis);
        this.keys = List.of("{" + namespace + "}:values", "{" + namespace + "}:expiry");
        this.positiveMillis = positive.toMillis(); this.negativeMillis = negative.toMillis();
        this.idleMillis = Math.max(positiveMillis, negativeMillis); this.capacity = capacity;
    }
    private String execute(String operation, String code, boolean value) {
        AirportExistenceCache.validateCode(code);
        List<?> result = redis.execute(COMMAND, keys, operation, code, value ? "1" : "0",
                Long.toString(value ? positiveMillis : negativeMillis), Integer.toString(capacity), Long.toString(idleMillis));
        if (result == null || result.size() != 3) throw new IllegalStateException("Resultado Redis inválido");
        size.set(((Number) result.get(1)).longValue());
        evictions.addAndGet(((Number) result.get(2)).longValue());
        return result.getFirst().toString();
    }
    @Override public Optional<Boolean> get(String code) {
        String value = execute("get", code, false);
        if (value.isEmpty()) return Optional.empty();
        if (!value.equals("0") && !value.equals("1")) throw new IllegalStateException("Valor Redis inválido");
        return Optional.of(value.equals("1"));
    }
    @Override public void put(String code, boolean exists) { execute("put", code, exists); }
    @Override public void invalidate(String code) { execute("invalidate", code, false); }
    /** Último tamaño observado globalmente; no hace I/O durante la lectura de métricas. */
    @Override public long size() { return size.get(); }
    @Override public long evictions() { return evictions.get(); }
}
