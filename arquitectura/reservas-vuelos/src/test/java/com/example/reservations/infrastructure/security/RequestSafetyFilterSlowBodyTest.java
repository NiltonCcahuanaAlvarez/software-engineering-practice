package com.example.reservations.infrastructure.security;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

/**
 * Auditoría H13: el cuerpo de la petición se leía DENTRO del permiso de concurrencia, de modo que {@code maxConcurrent}
 * clientes lentos dejaban a todos los demás en 429. Ahora se lee antes, con un tiempo total máximo.
 */
class RequestSafetyFilterSlowBodyTest {
    private static final SecurityProblems PROBLEMS = new SecurityProblems(new ObjectMapper());

    /** Un flujo que entrega un byte cada {@code gapMillis}, o se queda bloqueado hasta {@code release}. */
    private static HttpServletRequest slow(MockHttpServletRequest base, long gapMillis, CountDownLatch release, CountDownLatch started) {
        return new HttpServletRequestWrapper(base) {
            @Override public ServletInputStream getInputStream() {
                return new ServletInputStream() {
                    @Override public int read() throws IOException {
                        started.countDown();
                        try {
                            if (release != null) { release.await(10, TimeUnit.SECONDS); throw new SocketTimeoutException("sin datos"); }
                            Thread.sleep(gapMillis);
                        } catch (InterruptedException e) { throw new IOException(e); }
                        return 'x';
                    }
                    /** Como Tomcat: devuelve lo disponible (1 byte) en vez de bloquear hasta llenar el búfer. */
                    @Override public int read(byte[] b, int off, int len) throws IOException { int c = read(); if (c < 0) return -1; b[off] = (byte) c; return 1; }
                    @Override public boolean isFinished() { return false; }
                    @Override public boolean isReady() { return true; }
                    @Override public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException(); }
                };
            }
        };
    }

    @Test void clientsThatNeverFinishTheirBodyDoNotConsumeTheConcurrencyPermit() throws Exception {
        // Un solo permiso: si el cuerpo se leyera dentro, el GET sano de abajo recibiría 429.
        var settings = new SecuritySettings("", "", "", 1000, 1, 1000);
        var filter = new RequestSafetyFilter(settings, PROBLEMS, Clock.systemUTC(), false, Duration.ofSeconds(30));
        var release = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        var slowResponse = new MockHttpServletResponse();
        var slowClient = new Thread(() -> {
            try { filter.doFilter(slow(new MockHttpServletRequest("POST", "/api/v1/reservas"), 0, release, started), slowResponse, (r, s) -> { throw new AssertionError("no debe llegar al controlador"); }); }
            catch (Exception ignored) { }
        });
        slowClient.start();
        try {
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            var healthy = new MockHttpServletResponse();
            var reached = new AtomicInteger();
            filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/reservas/1"), healthy, (r, s) -> reached.incrementAndGet());
            assertThat(healthy.getStatus()).as("el cliente lento no ocupa la plaza de trabajo").isEqualTo(200);
            assertThat(reached.get()).isEqualTo(1);
        } finally { release.countDown(); slowClient.join(5000); }
        assertThat(slowResponse.getStatus()).as("el que no envía nada recibe 408 al vencer el timeout de lectura").isEqualTo(408);
        assertThat(slowResponse.getHeader("Connection")).isEqualTo("close");
    }

    @Test void aClientThatDripsOneByteAtATimeIsCutOffAtTheTotalLimit() throws Exception {
        var settings = new SecuritySettings("", "", "", 1000, 4, 100_000);
        var filter = new RequestSafetyFilter(settings, PROBLEMS, Clock.systemUTC(), false, Duration.ofMillis(300));
        var response = new MockHttpServletResponse();
        long start = System.nanoTime();
        filter.doFilter(slow(new MockHttpServletRequest("POST", "/api/v1/reservas"), 50, null, new CountDownLatch(1)), response,
                (r, s) -> { throw new AssertionError("no debe llegar al controlador"); });
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        assertThat(response.getStatus()).isEqualTo(408);
        assertThat(response.getContentAsString()).contains("SOLICITUD_DEMASIADO_LENTA");
        assertThat(elapsedMs).as("corta cerca del límite, no cuando termina el goteo").isLessThan(3000);
    }

    @Test void aNormalBodyStillReachesTheControllerIntactAndTheOversizedOneStillGets413() throws Exception {
        var settings = new SecuritySettings("", "", "", 1000, 4, 20);
        var filter = new RequestSafetyFilter(settings, PROBLEMS, Clock.systemUTC());
        var request = new MockHttpServletRequest("POST", "/api/v1/reservas");
        request.setContent("{\"a\":1}".getBytes());
        var seen = new java.util.concurrent.atomic.AtomicReference<String>();
        filter.doFilter(request, new MockHttpServletResponse(), (r, s) -> seen.set(new String(r.getInputStream().readAllBytes())));
        assertThat(seen.get()).isEqualTo("{\"a\":1}");

        var big = new MockHttpServletRequest("POST", "/api/v1/reservas");
        big.setContent(new byte[21]);
        var res = new MockHttpServletResponse();
        filter.doFilter(big, res, (r, s) -> { throw new AssertionError("body bypass"); });
        assertThat(res.getStatus()).isEqualTo(413);
    }

    @Test void concurrencyIsStillLimitedWhileTheRequestIsBeingProcessed() throws Exception {
        var settings = new SecuritySettings("", "", "", 1000, 1, 1000);
        var filter = new RequestSafetyFilter(settings, PROBLEMS, Clock.systemUTC());
        var inside = new CountDownLatch(1);
        var leave = new CountDownLatch(1);
        var busy = new Thread(() -> {
            try { filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/reservas/1"), new MockHttpServletResponse(), (r, s) -> { inside.countDown(); try { leave.await(10, TimeUnit.SECONDS); } catch (InterruptedException ignored) { } }); }
            catch (Exception ignored) { }
        });
        busy.start();
        try {
            assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();
            var rejected = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/reservas/2"), rejected, (r, s) -> { throw new AssertionError("excede el límite"); });
            assertThat(rejected.getStatus()).isEqualTo(429);
        } finally { leave.countDown(); busy.join(5000); }
    }
}
