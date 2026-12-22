package com.example.reservations.application.messaging;
import java.time.Duration;
import java.util.function.DoubleSupplier;
public final class RetryPolicy {
    private final DoubleSupplier random;
    public RetryPolicy(DoubleSupplier random) { this.random=random; }
    /** Una espera fija con la misma variación (±20 %) que {@link #delay}: evita que todas las instancias reanuden a la vez. */
    public Duration jittered(Duration base) {
        double factor = 0.8 + 0.4 * Math.max(0, Math.min(1, random.getAsDouble()));
        return Duration.ofMillis((long) (base.toMillis() * factor));
    }
    public Duration delay(int attempts) {
        long base=Math.min(1800,30L << Math.min(6,Math.max(0,attempts-1)));
        return Duration.ofMillis((long)(base*1000*(0.8+0.4*Math.max(0,Math.min(1,random.getAsDouble())))));
    }
}
