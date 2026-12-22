package com.example.reservations.infrastructure.adapter.out.airport;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.example.reservations.application.exception.ExternalCatalogException;
import com.example.reservations.application.port.out.AirportCatalog;
import com.example.reservations.infrastructure.adapter.out.cache.AirportExistenceCache;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import java.util.Optional;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

/**
 * Auditoría O-14 (docs/20-auditoria-observabilidad.md): cuando varias peticiones esperan la misma ciudad, el cargador es UNA de ellas.
 * El fallo se registraba sólo bajo la correlación de la que cargó; las que esperaban y recibieron ese fallo no dejaban ninguna línea.
 */
class CachingAirportCatalogSharedFailureLogTest {
    private static final AirportExistenceCache NO_CACHE = new AirportExistenceCache() {
        @Override public Optional<Boolean> get(String code) { return Optional.empty(); }
        @Override public void put(String code, boolean exists) { }
        @Override public void invalidate(String code) { }
        @Override public long size() { return 0; }
        @Override public long evictions() { return 0; }
    };
    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger("dependency.catalog");
    private final ListAppender<ILoggingEvent> lines = new ListAppender<>();
    @BeforeEach void attach() { lines.start(); logger.addAppender(lines); }
    @AfterEach void detach() { logger.detachAppender(lines); pool.shutdownNow(); }

    @Test void aRequestThatReceivesASharedFailureLeavesItsOwnRecordNamingTheRequestThatLoaded() throws Exception {
        var loaderInside = new CountDownLatch(1); var release = new CountDownLatch(1);
        AirportCatalog origin = code -> {
            loaderInside.countDown();
            try { release.await(10, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            throw new ExternalCatalogException(ExternalCatalogException.Kind.SERVER_ERROR, 500);
        };
        var catalog = new CachingAirportCatalog(origin, NO_CACHE);
        Future<Object> loader = pool.submit(() -> { MDC.put("correlationId", "peticion-que-carga"); try { return (Object) catalog.exists("LIM"); } catch (RuntimeException e) { return e; } finally { MDC.clear(); } });
        assertThat(loaderInside.await(10, TimeUnit.SECONDS)).isTrue();
        Future<Object> waiter = pool.submit(() -> { MDC.put("correlationId", "peticion-que-espera"); try { return (Object) catalog.exists("LIM"); } catch (RuntimeException e) { return e; } finally { MDC.clear(); } });
        Thread.sleep(300);                      // que el segundo llegue a esperar la carga ajena
        release.countDown();
        assertThat(loader.get(10, TimeUnit.SECONDS)).isInstanceOf(ExternalCatalogException.class);
        assertThat(waiter.get(10, TimeUnit.SECONDS)).isInstanceOf(ExternalCatalogException.class);

        var shared = lines.list.stream().filter(e -> e.getKeyValuePairs().stream().anyMatch(kv -> kv.key.equals("outcome") && "shared_failure".equals(kv.value))).toList();
        assertThat(shared).as("un registro por petición que esperaba").hasSize(1);
        assertThat(shared.getFirst().getMDCPropertyMap()).as("bajo SU correlación, no la del cargador").containsEntry("correlationId", "peticion-que-espera");
        assertThat(shared.getFirst().getKeyValuePairs()).extracting(kv -> kv.key + "=" + kv.value)
                .contains("event=dependency.call", "dependency=catalog", "loadedBy=peticion-que-carga");
        assertThat(shared.getFirst().getFormattedMessage() + shared.getFirst().getKeyValuePairs()).as("sin el código de ciudad").doesNotContain("LIM");
    }
}
