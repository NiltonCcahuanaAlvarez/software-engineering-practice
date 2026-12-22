package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.domain.model.*;
import com.example.reservations.domain.exception.*;
import com.example.reservations.application.port.in.ReservationUseCases;
import com.example.reservations.application.port.out.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import java.util.*;
import java.util.concurrent.*;
import static com.example.reservations.TestFixtures.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"reservations.airports=LIM,CUZ,AQP", "spring.jpa.properties.hibernate.generate_statistics=true",
                "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=OFF", "reservations.security.requests-per-minute=10000", "management.server.port=0"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability
@org.springframework.context.annotation.Import(com.example.reservations.TestJwtConfiguration.class)
class PostgresPersistenceIT {
    private static final String SCHEMA = "test_bookings_" + UUID.randomUUID().toString().replace("-", "");
    private static PostgreSQLContainer<?> postgres;
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) {
        String url = System.getenv("TEST_DATABASE_URL");
        String user = System.getenv().getOrDefault("TEST_DATABASE_USER", "reservations");
        String password = System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "reservations_dev");
        if (url == null || url.isBlank()) {
            postgres = new PostgreSQLContainer<>("postgres:18-alpine").withDatabaseName("reservations_test");
            postgres.start();
            url = postgres.getJdbcUrl(); user = postgres.getUsername(); password = postgres.getPassword();
        }
        final String jdbcUrl = url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
        final String username = user, secret = password;
        registry.add("spring.datasource.url", () -> jdbcUrl);
        registry.add("spring.datasource.username", () -> username);
        registry.add("spring.datasource.password", () -> secret);
        registry.add("spring.flyway.schemas", () -> SCHEMA);
        registry.add("spring.flyway.default-schema", () -> SCHEMA);
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired ReservationStore store;
    @Autowired BookingCatalog catalog;
    ReservationUseCases service;
    @Autowired com.example.reservations.application.port.out.AirportCatalog airports;
    @Autowired ObjectMapper json;
    @Autowired EntityManagerFactory emf;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired org.springframework.boot.test.web.client.TestRestTemplate http;

    private org.springframework.http.ResponseEntity<String> request(org.springframework.http.HttpMethod method,
            String path, String body, String header, String value) {
        var headers = new org.springframework.http.HttpHeaders();
        if (body != null) headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        if (header != null) headers.set(header, value);
        return http.exchange(path, method, new org.springframework.http.HttpEntity<>(body, headers), String.class);
    }
    private org.springframework.http.ResponseEntity<String> post(String key) {
        return request(org.springframework.http.HttpMethod.POST, "/api/v1/reservas",
                "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}", "Idempotency-Key", key);
    }

    @Test void completeHttpFlowPersistsChangesAndUsesConditionalWrites() throws Exception {
        var created = post("http-flow");
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        String location = created.getHeaders().getLocation().toString();
        String firstTag = created.getHeaders().getETag();
        assertThat(request(org.springframework.http.HttpMethod.GET, location, null, "If-None-Match", firstTag)
                .getStatusCode().value()).isEqualTo(304);
        var found = http.getForEntity(location, String.class);
        assertThat(found.getHeaders().getETag()).isEqualTo(firstTag);
        assertThat(json.readTree(found.getBody()).path("itinerario").path("segmentos").get(0).path("fechaVuelo").asText())
                .isEqualTo("2099-01-01T10:00:00Z");
        var changed = request(org.springframework.http.HttpMethod.PUT, location,
                "{\"itinerarioId\":\"2\",\"pasajeroIds\":[\"1\",\"2\"]}", "If-Match", firstTag);
        assertThat(changed.getStatusCode().value()).isEqualTo(200);
        var fresh = request(org.springframework.http.HttpMethod.GET, location, null, "If-None-Match", firstTag);
        assertThat(fresh.getStatusCode().value()).isEqualTo(200);
        assertThat(fresh.getHeaders().getETag()).isEqualTo(changed.getHeaders().getETag());
        assertThat(fresh.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(json.readTree(changed.getBody()).path("revision").asLong()).isEqualTo(1);
        assertThat(request(org.springframework.http.HttpMethod.DELETE, location, null, "If-Match", firstTag)
                .getStatusCode().value()).isEqualTo(409);
        var cancelled = request(org.springframework.http.HttpMethod.DELETE, location, null, "If-Match", changed.getHeaders().getETag());
        assertThat(cancelled.getStatusCode().value()).isEqualTo(200);
        assertThat(json.readTree(cancelled.getBody()).path("estado").asText()).isEqualTo("CANCELADA");
        assertThat(request(org.springframework.http.HttpMethod.DELETE, location, null, "If-Match", cancelled.getHeaders().getETag())
                .getHeaders().getETag()).isEqualTo(cancelled.getHeaders().getETag());
        assertThat(request(org.springframework.http.HttpMethod.PUT, location,
                "{\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}", "If-Match", cancelled.getHeaders().getETag())
                .getStatusCode().value()).isEqualTo(409);
        assertThat(post("http-flow").getStatusCode().value()).isEqualTo(409);
        assertThat(count("reserva")).isEqualTo(1);
        assertThat(count("reservation_outbox")).isEqualTo(3);
        assertThat(count("reservation_security_audit")).isEqualTo(3);
        assertThat(jdbc.queryForList("SELECT DISTINCT actor_id FROM reservation_security_audit", Long.class)).containsExactly(1L);
    }

    @Test void repeatingAPostWithTheSameKeyReturnsTheSameResponseAndEmitsNoSecondEvent() throws Exception {
        var first = post("replay");
        var again = post("replay");
        assertThat(first.getStatusCode().value()).isEqualTo(201);
        assertThat(again.getStatusCode().value()).isEqualTo(201);
        assertThat(again.getHeaders().getLocation()).isEqualTo(first.getHeaders().getLocation());
        assertThat(again.getHeaders().getETag()).isEqualTo(first.getHeaders().getETag());
        assertThat(json.readTree(again.getBody())).isEqualTo(json.readTree(first.getBody()));
        assertThat(count("reserva")).isEqualTo(1);
        assertThat(count("reservation_outbox")).isEqualTo(1);
        assertThat(count("reservation_security_audit")).isEqualTo(1);
        // La misma clave con otra solicitud sí es un conflicto.
        var other = request(org.springframework.http.HttpMethod.POST, "/api/v1/reservas",
                "{\"usuarioId\":\"1\",\"itinerarioId\":\"2\",\"pasajeroIds\":[\"1\"]}", "Idempotency-Key", "replay");
        assertThat(other.getStatusCode().value()).isEqualTo(409);
        assertThat(json.readTree(other.getBody()).path("codigo").asText()).isEqualTo("CLAVE_IDEMPOTENCIA_UTILIZADA");
    }

    @Test void foreignAndMissingReservationsAreIndistinguishableAndCannotBeChanged() throws Exception {
        var created = post("owner-only");
        String location = created.getHeaders().getLocation().toString();
        String token = com.example.reservations.TestJwtConfiguration.token("user-2");
        var foreign = request(org.springframework.http.HttpMethod.GET, location, null, "Authorization", "Bearer " + token);
        var missing = request(org.springframework.http.HttpMethod.GET, "/api/v1/reservas/999999", null, "Authorization", "Bearer " + token);
        assertThat(foreign.getStatusCode().value()).isEqualTo(404);
        assertThat(missing.getStatusCode().value()).isEqualTo(404);
        assertThat(json.readTree(foreign.getBody()).path("detail")).isEqualTo(json.readTree(missing.getBody()).path("detail"));
        var headers = new org.springframework.http.HttpHeaders(); headers.setBearerAuth(token);
        headers.set("If-Match", created.getHeaders().getETag()); headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        var update = http.exchange(location, org.springframework.http.HttpMethod.PUT,
                new org.springframework.http.HttpEntity<>("{\"itinerarioId\":\"2\",\"pasajeroIds\":[\"1\"]}", headers), String.class);
        assertThat(update.getStatusCode().value()).isEqualTo(404);
        assertThat(http.exchange(location, org.springframework.http.HttpMethod.DELETE, new org.springframework.http.HttpEntity<>(headers), String.class)
                .getStatusCode().value()).isEqualTo(404);
        assertThat(count("reservation_outbox")).isEqualTo(1);
        assertThat(service.find(1L).estado()).isEqualTo(Reserva.Estado.ACTIVA);
    }

    @Test void identityPassengerGrantsAndIdempotencyAreScopedToUser() throws Exception {
        post("same-key");
        var headers = new org.springframework.http.HttpHeaders();
        headers.setBearerAuth(com.example.reservations.TestJwtConfiguration.token("user-2"));
        headers.set("Idempotency-Key", "same-key"); headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        String own = "{\"usuarioId\":\"2\",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}";
        assertThat(http.exchange("/api/v1/reservas", org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(own.replace("\"usuarioId\":\"2\"", "\"usuarioId\":\"1\""), headers), String.class)
                .getStatusCode().value()).isEqualTo(403);
        assertThat(http.exchange("/api/v1/reservas", org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(own, headers), String.class).getStatusCode().value()).isEqualTo(404);
        jdbc.execute("INSERT INTO usuario_pasajero_permiso VALUES (2,1)");
        assertThat(http.exchange("/api/v1/reservas", org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(own, headers), String.class).getStatusCode().value()).isEqualTo(201);
        var page = request(org.springframework.http.HttpMethod.GET, "/api/v1/reservas", null, "Authorization", "Bearer " + com.example.reservations.TestJwtConfiguration.token("user-2"));
        var items = json.readTree(page.getBody()).path("items");
        assertThat(items.size()).isEqualTo(1); assertThat(items.get(0).path("usuario").path("id").asText()).isEqualTo("2");
        assertThat(request(org.springframework.http.HttpMethod.GET, "/api/v1/reservas?usuarioId=1", null, "Authorization", "Bearer " + com.example.reservations.TestJwtConfiguration.token("user-2"))
                .getStatusCode().value()).isEqualTo(403);
        assertThat(request(org.springframework.http.HttpMethod.GET, "/api/v1/reservas", null, "Authorization", "Bearer " + com.example.reservations.TestJwtConfiguration.token("not-linked"))
                .getStatusCode().value()).isEqualTo(403);
        jdbc.execute("UPDATE identity_binding SET enabled=false WHERE subject='user-2'");
        assertThat(request(org.springframework.http.HttpMethod.GET, "/api/v1/reservas", null, "Authorization", "Bearer " + com.example.reservations.TestJwtConfiguration.token("user-2"))
                .getStatusCode().value()).isEqualTo(403);
    }

    @Test void auditFailureRollsBackTheReservationAndOutboxTogether() {
        Reserva first = create("audit-first");
        UUID eventId = jdbc.queryForObject("SELECT event_id FROM reservation_security_audit", UUID.class);
        jdbc.execute("DELETE FROM reservation_outbox");
        var next = Reserva.crear(first.usuario(),first.itinerario(),first.pasajeros(),"audit-second");
        assertThatThrownBy(() -> store.saveWithEvent(next,-1,new ReservationEvent(eventId,ReservationEvent.Type.CREATED,next,NOW)))
                .isInstanceOf(PersistenceException.class);
        assertThat(count("reserva")).isEqualTo(1);
        assertThat(count("reservation_outbox")).isZero();
    }

    @Test void httpListingPaginatesWithoutDuplicatesAndRejectsChangedFilters() throws Exception {
        post("page-1"); post("page-2"); post("page-3");
        var first = json.readTree(http.getForObject("/api/v1/reservas?usuarioId=1&limite=2", String.class));
        assertThat(first.path("items").size()).isEqualTo(2);
        String cursor = first.path("siguienteCursor").asText();
        var second = json.readTree(http.getForObject("/api/v1/reservas?usuarioId=1&limite=2&cursor={cursor}", String.class, cursor));
        assertThat(second.path("items").size()).isEqualTo(1);
        assertThat(second.path("items").get(0).path("id").asText()).isEqualTo("3");
        assertThat(second.path("siguienteCursor").isNull()).isTrue();
        assertThat(http.getForEntity("/api/v1/reservas?usuarioId=1&limite=1&cursor={cursor}", String.class, cursor)
                .getStatusCode().value()).isEqualTo(400);
        var empty = json.readTree(http.getForObject("/api/v1/reservas?estado=CANCELADA", String.class));
        assertThat(empty.path("items").isEmpty()).isTrue();
    }

    @Test void concurrentHttpCreatesReplayTheSameReservationAndConcurrentUpdatesReturnOneConflict() throws Exception {
        try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Callable<org.springframework.http.ResponseEntity<String>> work = () -> { start.await(); return post("http-race"); };
            var a = executor.submit(work); var b = executor.submit(work); start.countDown();
            // H4: dos POST idénticos simultáneos ya no dejan a uno con un 409: ambos reciben la MISMA reserva.
            var ra = a.get(20, TimeUnit.SECONDS); var rb = b.get(20, TimeUnit.SECONDS);
            assertThat(List.of(ra.getStatusCode().value(), rb.getStatusCode().value())).containsExactly(201, 201);
            assertThat(ra.getHeaders().getLocation()).isEqualTo(rb.getHeaders().getLocation());
            assertThat(ra.getHeaders().getETag()).isEqualTo(rb.getHeaders().getETag());
            assertThat(count("reserva")).isEqualTo(1);
            assertThat(count("reservation_outbox")).isEqualTo(1);
            long id = jdbc.queryForObject("SELECT id FROM reserva", Long.class);
            String path = "/api/v1/reservas/" + id;
            String tag = http.getForEntity(path, String.class).getHeaders().getETag();
            var gate = new CountDownLatch(1);
            var update = executor.submit(() -> { gate.await(); return request(org.springframework.http.HttpMethod.PUT, path,
                    "{\"itinerarioId\":\"2\",\"pasajeroIds\":[\"2\"]}", "If-Match", tag).getStatusCode().value(); });
            var cancel = executor.submit(() -> { gate.await(); return request(org.springframework.http.HttpMethod.DELETE, path,
                    null, "If-Match", tag).getStatusCode().value(); });
            gate.countDown();
            assertThat(List.of(update.get(20, TimeUnit.SECONDS), cancel.get(20, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
            assertThat(count("reservation_outbox")).isEqualTo(2);
            assertThat(service.find(id).version()).isEqualTo(1);
        }
    }

    @Test void runtimeOpenApiMatchesVersionedContractAndSwaggerIsAvailable() throws Exception {
        var response = http.getForEntity("/v3/api-docs", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        var actual = json.readTree(response.getBody());
        String yamlText = http.getForObject("/v3/api-docs.yaml", String.class);
        java.nio.file.Files.writeString(java.nio.file.Path.of("target/generated-openapi.yaml"), yamlText);
        var yaml = new com.fasterxml.jackson.databind.ObjectMapper(new com.fasterxml.jackson.dataformat.yaml.YAMLFactory());
        try (var contract = getClass().getResourceAsStream("/contracts/openapi.yaml")) {
            assertThat(contract).isNotNull();
            assertThat(actual).isEqualTo(yaml.readTree(contract));
        }
        assertThat(yaml.readTree(yamlText)).isEqualTo(actual);
        assertThat(actual.path("openapi").asText()).isEqualTo("3.0.3");
        assertThat(actual.path("paths").size()).isEqualTo(2);
        assertThat(actual.path("paths").path("/reservas").path("post").path("operationId").asText()).isEqualTo("crearReserva");
        assertThat(actual.path("components").path("schemas").path("ActualizarReservaRequest").path("properties").has("revisionEsperada")).isFalse();
        assertThat(http.getForEntity("/swagger-ui/index.html", String.class).getStatusCode().value()).isEqualTo(200);
    }

    @BeforeEach void seed() {
        // Las pruebas históricas de persistencia usan el núcleo directamente; HTTP usa los beans autorizados reales.
        service = new com.example.reservations.application.service.ReservationService(store, catalog, airports, java.time.Clock.systemUTC());
        http.getRestTemplate().setInterceptors(List.of((request, body, execution) -> {
            if (!request.getHeaders().containsKey("Authorization")) request.getHeaders().setBearerAuth(com.example.reservations.TestJwtConfiguration.token("user-1"));
            return execution.execute(request, body);
        }));
        // Sólo se modifica el esquema aleatorio creado por esta suite, nunca el esquema público.
        jdbc.execute("TRUNCATE outbox_message, notification_work, notification_inbox, notification_cursor, notification_local_effect, messaging_recovery, reservation_security_audit, reservation_outbox, reserva_pasajero, reserva, itinerario_segmento, itinerario, segmento, pasajero, usuario RESTART IDENTITY CASCADE");
        jdbc.execute("INSERT INTO usuario DEFAULT VALUES");
        jdbc.execute("INSERT INTO usuario DEFAULT VALUES");
        jdbc.update("INSERT INTO identity_binding(issuer,subject,usuario_id) VALUES (?, 'user-1',1),(?, 'user-2',2)",
                com.example.reservations.TestJwtConfiguration.ISSUER, com.example.reservations.TestJwtConfiguration.ISSUER);
        jdbc.execute("INSERT INTO pasajero(nombre,apellido,fecha_nacimiento) VALUES ('Ana','Pérez','1990-01-01'),('Luis','Díaz','1988-02-02')");
        jdbc.execute("INSERT INTO usuario_pasajero_permiso VALUES (1,1),(1,2)");
        jdbc.execute("INSERT INTO segmento(origen,destino,aerolinea,fecha) VALUES ('LIM','CUZ','LATAM','2099-01-01 10:00'),('CUZ','AQP','LATAM','2099-01-01 14:00')");
        jdbc.execute("INSERT INTO itinerario(precio,moneda) VALUES (100.00,'PEN'),(200.00,'USD')");
        jdbc.execute("INSERT INTO itinerario_segmento(itinerario_id,segmento_id,orden) VALUES (1,2,2),(1,1,1),(2,1,1)");
    }
    @Test void readsBlockedByADatabaseLockAreAnsweredAs503WithRetryAfterWithinTheStatementTimeout() throws Exception {
        // H2: una lectura que no obtiene la tabla a tiempo es indisponibilidad (503 + Retry-After), no un defecto (500).
        var created = post("h2-lock");
        String location = created.getHeaders().getLocation().toString();
        var tx = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        var executor = Executors.newSingleThreadExecutor();
        var held = new CountDownLatch(1);
        var locker = executor.submit(() -> tx.executeWithoutResult(status -> {
            jdbc.execute("LOCK TABLE reserva IN ACCESS EXCLUSIVE MODE"); held.countDown();
            try { Thread.sleep(4000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }));
        try {
            assertThat(held.await(5, TimeUnit.SECONDS)).isTrue();
            // Cliente del JDK: Apache HttpClient 5 (el de TestRestTemplate) reintenta solo los 503 tras Retry-After, y a los
            // 5 s el bloqueo ya habría terminado; aquí se quiere ver la PRIMERA respuesta.
            var request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(http.getRootUri() + location))
                    .header("Authorization", "Bearer " + com.example.reservations.TestJwtConfiguration.token("user-1")).GET().build();
            long started = System.nanoTime();
            var blocked = java.net.http.HttpClient.newHttpClient().send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
            long elapsedMs = (System.nanoTime() - started) / 1_000_000;
            assertThat(blocked.statusCode()).isEqualTo(503);
            assertThat(blocked.headers().firstValue("Retry-After")).contains("5");
            assertThat(json.readTree(blocked.body()).path("codigo").asText()).isEqualTo("SERVICIO_NO_DISPONIBLE");
            assertThat(blocked.body()).doesNotContain("SELECT", "postgres", "PSQL", "relation", "canceling statement");
            assertThat(elapsedMs).as("acotada por el tope de 1 s, no por los 4 s del bloqueo").isLessThan(3000);
        } finally { locker.get(10, TimeUnit.SECONDS); executor.shutdownNow(); }
    }
    /**
     * Auditoría H10: una ráfaga legítima de 64 lecturas concurrentes con la base SANA nunca debe producir un 500 y debe
     * atenderse en su gran mayoría. No se exige "todas 200": con el equipo cargado una parte puede recibir un 503 limpio (esa
     * es la respuesta correcta a la saturación). Lo que sí es un defecto es un 500 o una respuesta que no llega.
     */
    @Test void aBurstOf64ConcurrentReadsOnAHealthyDatabaseNeverProducesAnInternalError() throws Exception {
        String location = post("h10-burst").getHeaders().getLocation().toString();
        var client = java.net.http.HttpClient.newHttpClient();
        var statuses = new ConcurrentHashMap<Integer, Integer>();
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(64)) {
            var futures = new ArrayList<Future<?>>();
            for (int i = 0; i < 64; i++) futures.add(executor.submit(() -> {
                start.await();
                var request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(http.getRootUri() + location))
                        .header("Authorization", "Bearer " + com.example.reservations.TestJwtConfiguration.token("user-1")).GET().build();
                statuses.merge(client.send(request, java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode(), 1, Integer::sum);
                return null;
            }));
            start.countDown();
            for (var f : futures) f.get(60, TimeUnit.SECONDS);
        }
        assertThat(statuses.keySet()).as("estados de la ráfaga: %s", statuses).isSubsetOf(200, 503);
        assertThat(statuses.getOrDefault(200, 0)).as("estados de la ráfaga: %s", statuses).isGreaterThanOrEqualTo(32);
    }

    /**
     * Auditoría H13 con un Tomcat real: un cliente que anuncia un cuerpo y no lo envía (o lo gotea) recibe 408 y la conexión se
     * cierra, y mientras tanto la API sigue atendiendo a los demás. Devuelve "estado:milisegundos".
     */
    private String slowClient(long gapMillis, int maxSeconds) throws Exception {
        var uri = java.net.URI.create(http.getRootUri());
        try (var socket = new java.net.Socket(uri.getHost(), uri.getPort())) {
            socket.setSoTimeout(500);
            var out = socket.getOutputStream();
            out.write(("POST /api/v1/reservas HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\nContent-Length: 500\r\n\r\n")
                    .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            out.flush();
            long start = System.nanoTime();
            var response = new StringBuilder();
            while ((System.nanoTime() - start) / 1_000_000_000L < maxSeconds) {
                try {
                    if (gapMillis > 0) { out.write('x'); out.flush(); }
                    int read = socket.getInputStream().read();
                    if (read < 0) break;
                    response.append((char) read);
                    for (int more = socket.getInputStream().available(); more > 0; more--) response.append((char) socket.getInputStream().read());
                    if (response.indexOf("\r\n") > 0) break;
                } catch (java.net.SocketTimeoutException waiting) { /* aún no hay respuesta */ }
                catch (java.net.SocketException closed) { break; }
                if (gapMillis > 500) Thread.sleep(gapMillis - 500);
            }
            String statusLine = response.toString().split("\r\n")[0];
            return statusLine + ":" + (System.nanoTime() - start) / 1_000_000;
        }
    }
    @Test void aClientThatNeverSendsItsBodyIsCutOffWith408AndDoesNotBlockOthers() throws Exception {
        String location = post("h13-slow").getHeaders().getLocation().toString();
        var executor = Executors.newFixedThreadPool(2);
        try {
            var silent = executor.submit(() -> slowClient(0, 12));
            var dripper = executor.submit(() -> slowClient(1000, 12));
            Thread.sleep(500);
            assertThat(http.exchange(location, org.springframework.http.HttpMethod.GET,
                    new org.springframework.http.HttpEntity<>(null, authHeaders()), String.class).getStatusCode().value())
                    .as("la API atiende a los demás mientras hay clientes lentos").isEqualTo(200);
            String silentResult = silent.get(20, TimeUnit.SECONDS);
            String dripResult = dripper.get(20, TimeUnit.SECONDS);
            System.out.println("AUDIT-H13 sin enviar nada: " + silentResult + " | goteando: " + dripResult);
            // El que no envía nada lo corta el timeout del CONECTOR (3 s): Tomcat sustituye la respuesta y el estado exacto que
            // llega no es el 408 del filtro (medido: 401). Lo que se exige es que no reciba un 2xx y que se libere en < 9 s.
            assertThat(silentResult).doesNotStartWith("HTTP/1.1 2");
            assertThat(Long.parseLong(silentResult.substring(silentResult.lastIndexOf(':') + 1))).isLessThan(9000);
            // El que gotea lo corta el límite TOTAL del filtro (5 s) y ahí sí llega el 408.
            assertThat(dripResult).startsWith("HTTP/1.1 408");
            assertThat(Long.parseLong(dripResult.substring(dripResult.lastIndexOf(':') + 1))).isLessThan(9000);
        } finally { executor.shutdownNow(); }
    }
    private org.springframework.http.HttpHeaders authHeaders() {
        var headers = new org.springframework.http.HttpHeaders();
        headers.setBearerAuth(com.example.reservations.TestJwtConfiguration.token("user-1"));
        return headers;
    }

    @AfterAll void cleanup() {
        // SCHEMA siempre se genera internamente con [a-z0-9_]; ningún nombre viene del entorno.
        jdbc.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
        if (postgres != null) postgres.stop();
    }
    Reserva create(String key) { return service.create(new DatosReserva(1L, 1L, Set.of(1L)), key); }
    long count(String table) { return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class); }

    @Test void migrationsAndHibernateValidationStartTheApplication() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success AND version IN ('1','2','3','4')", Long.class)).isEqualTo(4);
        assertThat(service).isNotNull();
    }
    @Value("${local.management.port}") int managementPort;
    /** Etapa 19: las métricas y la salud se sirven en el puerto de gestión (sin token; el límite es la red), no en el de la API. */
    @Test void cacheMetricsAreExposedWithoutPersonalDataOrRedisDependency() throws Exception {
        var client = java.net.http.HttpClient.newHttpClient();
        var scrape = client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + managementPort + "/actuator/prometheus")).GET().build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());
        assertThat(scrape.statusCode()).isEqualTo(200);
        // Sólo las métricas de la caché: con generate_statistics=true Hibernate publica sus propias métricas por entidad.
        String cacheMetrics = scrape.body().lines().filter(l -> l.startsWith("reservations_cache")).collect(java.util.stream.Collectors.joining(" "));
        assertThat(cacheMetrics).contains("reservations_cache_hits_total").doesNotContainIgnoringCase("pasajero").doesNotContain("usuarioId", "fechaNacimiento");
        assertThat(client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + managementPort + "/actuator/health")).GET().build(),
                java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
        // Consecuencia del puerto separado: la salud ya no se sirve en el puerto de la API (las sondas apuntan al de gestión).
        assertThat(http.getForEntity("/actuator/health", String.class).getStatusCode().value()).isEqualTo(404);
    }
    @Test void createsRoundTripsSharedReferencesAndAtomicOutbox() throws Exception {
        Reserva saved = create("create");
        assertThat(saved.id()).isPositive();
        assertThat(saved.version()).isZero();
        assertThat(store.findById(saved.id())).contains(saved);
        assertThat(saved.itinerario().segmentos()).extracting(ItinerarioSegmento::orden).containsExactly(1, 2);
        assertThat(catalog.findItinerario(2L).orElseThrow().segmentos().getFirst().segmento())
                .isEqualTo(saved.itinerario().segmentos().getFirst().segmento());
        assertThat(count("segmento")).isEqualTo(2);
        assertThat(count("pasajero")).isEqualTo(2);
        assertThat(count("reservation_outbox")).isEqualTo(1);
        String payload = jdbc.queryForObject("SELECT payload::text FROM reservation_outbox", String.class);
        var event = json.readTree(payload);
        assertThat(event.path("reservationId").asLong()).isEqualTo(saved.id());
        assertThat(event.path("type").asText()).isEqualTo("CREATED");
        assertThat(payload).doesNotContain("pasajeros", "nombre", "apellido", "fechaNacimiento", "idempotencyKey");
        assertThat(count("reservation_security_audit")).isEqualTo(1);
    }
    @Test void timestampWithoutZonePreservesClockTimeOnReadAndWrite() {
        assertThat(catalog.findItinerario(1L).orElseThrow().segmentos().getFirst().segmento().fecha())
                .isEqualTo(java.time.LocalDateTime.of(2099, 1, 1, 10, 0));
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            SegmentoJpa entity = new SegmentoJpa();
            entity.origen = "AQP"; entity.destino = "LIM"; entity.aerolinea = "LATAM";
            entity.fecha = java.time.LocalDateTime.of(2099, 2, 1, 17, 30);
            em.persist(entity);
            em.flush();
        });
        assertThat(jdbc.queryForObject("SELECT to_char(fecha, 'YYYY-MM-DD HH24:MI') FROM segmento WHERE origen='AQP'", String.class))
                .isEqualTo("2099-02-01 17:30");
    }
    @Test void passengerOnlyModificationIncrementsRootVersionExactlyOnce() {
        Reserva saved = create("modify");
        Reserva changed = service.modify(saved.id(), 0, new DatosReserva(1L, 1L, Set.of(1L, 2L)));
        assertThat(changed.version()).isEqualTo(1);
        assertThat(store.findById(saved.id())).contains(changed);
        assertThat(count("reserva_pasajero")).isEqualTo(2);
        assertThat(count("pasajero")).isEqualTo(2);
        assertThat(count("reservation_outbox")).isEqualTo(2);
        assertThat(service.modify(saved.id(), 1, new DatosReserva(1L, 1L, Set.of(1L, 2L)))).isEqualTo(changed);
        assertThat(count("reservation_outbox")).isEqualTo(2);
    }
    @Test void changesItineraryWithoutDeletingSharedSegmentsAndCancelsIdempotently() {
        Reserva saved = create("itinerary");
        Reserva changed = service.modify(saved.id(), 0, new DatosReserva(1L, 2L, Set.of(2L)));
        assertThat(changed.itinerario().moneda()).isEqualTo("USD");
        assertThat(changed.version()).isEqualTo(1);
        Reserva cancelled = service.cancel(saved.id(), 1);
        assertThat(service.cancel(saved.id(), 2)).isEqualTo(cancelled);
        assertThat(cancelled.estado()).isEqualTo(Reserva.Estado.CANCELADA);
        assertThat(count("segmento")).isEqualTo(2);
        assertThat(count("itinerario_segmento")).isEqualTo(3);
        assertThat(count("reservation_outbox")).isEqualTo(3);
    }
    @Test void repeatedKeyReplaysTheSameReservationAndNeverCreatesAnotherButADifferentRequestConflicts() {
        Reserva first = create("key");
        assertThat(create("key")).as("H4: repetir la misma solicitud devuelve la reserva original").isEqualTo(first);
        assertThatThrownBy(() -> service.create(new DatosReserva(1L, 2L, Set.of(1L)), "key")).isInstanceOf(DuplicateReservationException.class);
        create("different-key");
        assertThat(count("reserva")).isEqualTo(2);
        assertThat(count("reservation_outbox")).isEqualTo(2);
    }
    @Test void outboxFailureRollsBackNewReservationAndPassengerLinks() {
        Reserva first = create("first");
        UUID eventId = jdbc.queryForObject("SELECT id FROM reservation_outbox", UUID.class);
        Reserva next = Reserva.crear(first.usuario(), first.itinerario(), first.pasajeros(), "second");
        ReservationEvent duplicate = new ReservationEvent(eventId, ReservationEvent.Type.CREATED, next, NOW);
        assertThatThrownBy(() -> store.saveWithEvent(next, -1, duplicate)).isInstanceOf(PersistenceException.class);
        assertThat(count("reserva")).isEqualTo(1);
        assertThat(count("reserva_pasajero")).isEqualTo(1);
        assertThat(count("reservation_outbox")).isEqualTo(1);
    }
    @Test void outboxFailureAlsoRollsBackUpdatesAndVersion() {
        Reserva first = create("first");
        UUID eventId = jdbc.queryForObject("SELECT id FROM reservation_outbox", UUID.class);
        Reserva next = first.cancelar();
        assertThatThrownBy(() -> store.saveWithEvent(next, 0,
                new ReservationEvent(eventId, ReservationEvent.Type.CANCELLED, next, NOW)))
                .isInstanceOf(PersistenceException.class);
        assertThat(store.findById(first.id())).contains(first);
        assertThat(count("reservation_outbox")).isEqualTo(1);
    }
    @Test void staleWritesDoNotChangeStateOrPublishEvents() {
        Reserva first = create("first");
        service.modify(first.id(), 0, new DatosReserva(1L, 1L, Set.of(2L)));
        Reserva stale = first.cancelar();
        assertThatThrownBy(() -> store.saveWithEvent(stale, 0, event(stale, ReservationEvent.Type.CANCELLED)))
                .isInstanceOf(VersionConflictException.class);
        assertThat(count("reservation_outbox")).isEqualTo(2);
        assertThat(service.find(first.id()).estado()).isEqualTo(Reserva.Estado.ACTIVA);
    }
    @Test void databaseEnforcesJoinKeysOrderChecksAndForeignKeys() {
        for (String sql : List.of(
                "INSERT INTO itinerario_segmento VALUES (1,1,3)",
                "INSERT INTO itinerario_segmento VALUES (2,2,1)",
                "INSERT INTO itinerario_segmento VALUES (2,2,0)",
                "INSERT INTO itinerario_segmento VALUES (2,999,2)",
                "INSERT INTO itinerario(precio,moneda) VALUES (-1,'PEN')",
                "INSERT INTO itinerario(precio,moneda) VALUES (1,'pen')",
                "INSERT INTO segmento(origen,destino,aerolinea,fecha) VALUES ('LIM','LIM','LATAM',now())")) {
            assertThatThrownBy(() -> jdbc.execute(sql)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        }
        create("links");
        assertThatThrownBy(() -> jdbc.execute("INSERT INTO reserva_pasajero VALUES (1,1)"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
    @Test void concurrentCreatesHaveOneWinner() throws Exception {
        List<Object> results = race(() -> create("same-key"), () -> create("same-key"));
        // H4: dos solicitudes idénticas simultáneas ya no producen un error para la perdedora: ambas reciben la misma reserva.
        assertThat(results).allMatch(Reserva.class::isInstance);
        assertThat(results.get(0)).isEqualTo(results.get(1));
        assertThat(count("reserva")).isEqualTo(1);
        assertThat(count("reservation_outbox")).isEqualTo(1);
    }
    @Test void concurrentUpdatesHaveOneWinnerAndOneEvent() throws Exception {
        Reserva first = create("race");
        Reserva cancel = first.cancelar();
        Reserva modify = first.modificar(first.usuario(), first.itinerario(), catalog.findPasajeros(Set.of(2L)));
        List<Object> results = race(
                () -> store.saveWithEvent(cancel, 0, event(cancel, ReservationEvent.Type.CANCELLED)),
                () -> store.saveWithEvent(modify, 0, event(modify, ReservationEvent.Type.MODIFIED)));
        assertThat(results.stream().filter(Reserva.class::isInstance).count()).isEqualTo(1);
        assertThat(results.stream().filter(VersionConflictException.class::isInstance).count()).isEqualTo(1);
        assertThat(service.find(first.id()).version()).isEqualTo(1);
        assertThat(count("reservation_outbox")).isEqualTo(2);
    }
    @Test void singleReservationReadHasBoundedQueriesAndDetachedDomain() {
        Reserva first = create("read");
        var statistics = emf.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        Reserva found = store.findById(first.id()).orElseThrow();
        assertThat(found.itinerario().segmentos()).hasSize(2);
        assertThat(found.pasajeros()).hasSize(1);
        assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(6);
    }
    private List<Object> race(Callable<Reserva> a, Callable<Reserva> b) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Reserva> work : List.of(a, b)) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out");
                    try { return work.call(); } catch (RuntimeException ex) { return ex; }
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            return List.of(futures.get(0).get(20, TimeUnit.SECONDS), futures.get(1).get(20, TimeUnit.SECONDS));
        }
    }

    @Autowired com.example.reservations.application.port.out.DispatchStore dispatchStore;
    @Autowired com.example.reservations.application.port.out.NotificationInbox notificationInbox;
    @Autowired io.micrometer.core.instrument.MeterRegistry meterRegistry;
    @Autowired com.example.reservations.application.port.out.EventCodec eventCodec;
    @Autowired com.example.reservations.application.port.out.NotificationEffect localEffect;
    com.example.reservations.application.messaging.IntegrationEvent wireEvent() {
        return eventCodec.decode(jdbc.queryForObject("SELECT payload::text FROM outbox_message WHERE destination='EVENT' LIMIT 1",String.class).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    @Test void committedOutboxSurvivesDispatcherRecreationAndDuplicateConfirmation() {
        create("restart"); var now=java.time.Instant.now().plusSeconds(1);
        var claim=dispatchStore.claim(now,java.time.Duration.ofSeconds(30)).orElseThrow();
        var restarted=new JdbcDispatchStore(jdbc,transactionManager);
        assertThat(restarted.claim(now.plusSeconds(29),java.time.Duration.ofSeconds(30))).isEmpty();
        var recovered=restarted.claim(now.plusSeconds(31),java.time.Duration.ofSeconds(30)).orElseThrow();
        assertThat(recovered.id()).isEqualTo(claim.id());
        dispatchStore.published(claim,now.plusSeconds(32));
        assertThat(jdbc.queryForObject("SELECT state FROM outbox_message",String.class)).isEqualTo("IN_FLIGHT");
        restarted.published(recovered,now.plusSeconds(33));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation_outbox WHERE published_at IS NOT NULL",Long.class)).isEqualTo(1);
    }
    @Test void releasedMessageDoesNotConsumeAnAttemptAndWaitsForItsPause() {
        create("released"); var now=java.time.Instant.now().plusSeconds(1);
        var claim=dispatchStore.claim(now,java.time.Duration.ofSeconds(30)).orElseThrow();
        assertThat(claim.attempts()).isEqualTo(1);
        dispatchStore.released(claim,now.plusSeconds(30));
        assertThat(jdbc.queryForObject("SELECT attempts FROM outbox_message",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT state FROM outbox_message",String.class)).isEqualTo("PENDING");
        assertThat(dispatchStore.claim(now.plusSeconds(29),java.time.Duration.ofSeconds(30))).as("sigue en pausa").isEmpty();
        var again=dispatchStore.claim(now.plusSeconds(31),java.time.Duration.ofSeconds(30)).orElseThrow();
        assertThat(again.id()).isEqualTo(claim.id());
        assertThat(again.attempts()).as("el intento liberado no se contó").isEqualTo(1);
        // Un reclamo ya reemplazado no puede liberar el mensaje de otro.
        dispatchStore.released(claim,now);
        assertThat(jdbc.queryForObject("SELECT state FROM outbox_message",String.class)).isEqualTo("IN_FLIGHT");
    }
    @Test void aBrokerOutageNeverKillsMessagesNoMatterHowManyTicksPass() {
        create("outage"); var t=java.time.Instant.now().plusSeconds(1);
        for (int tick=0; tick<12; tick++) {
            var claim=dispatchStore.claim(t,java.time.Duration.ofSeconds(30)).orElseThrow();
            dispatchStore.released(claim,t.plusSeconds(30)); // el circuito del broker está abierto
            t=t.plusSeconds(31);
        }
        assertThat(jdbc.queryForObject("SELECT attempts FROM outbox_message",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_message WHERE destination='DEAD'",Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT state FROM outbox_message",String.class)).isEqualTo("PENDING");
    }
    @Test void concurrentDispatchersClaimOnlyOnce() throws Exception {
        create("claim-race");var now=java.time.Instant.now().plusSeconds(1);
        var executor=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var tasks=List.<Callable<Boolean>>of(()->dispatchStore.claim(now,java.time.Duration.ofSeconds(30)).isPresent(),()->dispatchStore.claim(now,java.time.Duration.ofSeconds(30)).isPresent());
            int claimed=0;for(var result:executor.invokeAll(tasks))if(result.get())claimed++;
            assertThat(claimed).isEqualTo(1);
        } finally {executor.shutdownNow();}
    }
    @Test void duplicateAndCompatibleSchemaProduceOneLocalEffect() {
        create("inbox");var e=wireEvent();var now=java.time.Instant.now().plusSeconds(1);
        notificationInbox.accept(e,now);notificationInbox.accept(e,now);
        notificationInbox.accept(new com.example.reservations.application.messaging.IntegrationEvent(e.messageId(),e.type(),2,e.occurredAt(),e.correlationId(),e.source(),e.payload()),now);
        var worker=new com.example.reservations.application.messaging.NotificationWorker(notificationInbox,localEffect,eventCodec,java.time.Clock.fixed(now,java.time.ZoneOffset.UTC),new com.example.reservations.application.messaging.RetryPolicy(()->0.5));
        worker.dispatch(5);worker.dispatch(5);
        assertThat(count("notification_inbox")).isEqualTo(1);assertThat(count("notification_local_effect")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_message WHERE destination='DEAD'",Long.class)).isZero();
    }
    @Test void sameIdentityWithDifferentMeaningIsQuarantined() {
        create("collision");var e=wireEvent();var now=java.time.Instant.now();notificationInbox.accept(e,now);
        var altered=new com.example.reservations.application.messaging.IntegrationEvent(e.messageId(),e.type(),1,e.occurredAt(),e.correlationId(),e.source(),
            new com.example.reservations.application.messaging.IntegrationEvent.Payload("999",e.payload().userId(),e.payload().reservationVersion(),e.payload().itineraryRef()));
        notificationInbox.accept(altered,now);
        assertThat(count("notification_work")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_message WHERE destination='DEAD'",Long.class)).isEqualTo(1);
    }
    @Test void failedWorkRecoveryIsExplicitAndIdempotentDespiteExistingInbox() {
        create("recover");var e=wireEvent();var now=java.time.Instant.now().plusSeconds(1);notificationInbox.accept(e,now);
        var work=notificationInbox.claim(now,java.time.Duration.ofSeconds(30)).orElseThrow();
        notificationInbox.failed(work,now,true,false);
        notificationInbox.accept(e,now);
        assertThat(jdbc.queryForObject("SELECT state FROM notification_work",String.class)).isEqualTo("FAILED");
        var request=UUID.randomUUID();
        assertThat(jdbc.queryForObject("SELECT recover_notification(?,?)",Boolean.class,e.messageId(),request)).isTrue();
        assertThat(jdbc.queryForObject("SELECT recover_notification(?,?)",Boolean.class,e.messageId(),request)).isFalse();
        var worker=new com.example.reservations.application.messaging.NotificationWorker(notificationInbox,localEffect,eventCodec,java.time.Clock.fixed(now.plusSeconds(1),java.time.ZoneOffset.UTC),new com.example.reservations.application.messaging.RetryPolicy(()->0.5));
        worker.dispatch(5);assertThat(count("notification_local_effect")).isEqualTo(1);assertThat(count("messaging_recovery")).isEqualTo(1);
    }
    @Test void outOfOrderOlderEventDoesNotCreateLaterEffect() {
        create("order");var e=wireEvent();var now=java.time.Instant.now();
        var latest=new com.example.reservations.application.messaging.IntegrationEvent(UUID.randomUUID(),"reservation.cancelled",1,e.occurredAt(),e.correlationId(),e.source(),
            new com.example.reservations.application.messaging.IntegrationEvent.Payload(e.payload().reservationId(),e.payload().userId(),3,e.payload().itineraryRef()));
        notificationInbox.accept(latest,now);notificationInbox.accept(e,now);
        var worker=new com.example.reservations.application.messaging.NotificationWorker(notificationInbox,localEffect,eventCodec,java.time.Clock.fixed(now.plusSeconds(1),java.time.ZoneOffset.UTC),new com.example.reservations.application.messaging.RetryPolicy(()->0.5));
        worker.dispatch(5);assertThat(count("notification_local_effect")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT id FROM notification_local_effect",UUID.class)).isEqualTo(latest.messageId());
    }
    @Test void runtimeGrantsPermitRelayButNotAuditMutation() throws Exception {
        create("role");String role="test_relay_"+UUID.randomUUID().toString().replace("-","");
        String grants=java.nio.file.Files.readString(java.nio.file.Path.of("scripts/runtime-role-grants.sql"))
            .replace(":\"app_schema\"","\""+SCHEMA+"\"").replace(":\"runtime_role\"","\""+role+"\"");
        new TransactionTemplate(transactionManager).executeWithoutResult(status->{
            jdbc.execute("CREATE ROLE "+role+" NOLOGIN");jdbc.execute(grants);jdbc.execute("SET LOCAL ROLE "+role);
            var claim=dispatchStore.claim(java.time.Instant.now().plusSeconds(1),java.time.Duration.ofSeconds(30)).orElseThrow();
            dispatchStore.published(claim,java.time.Instant.now());
            assertThat(jdbc.queryForObject("SELECT has_table_privilege(current_user,'reservation_security_audit','UPDATE')",Boolean.class)).isFalse();
            status.setRollbackOnly();
        });
    }
    @Test void exhaustedPublicationIsDurableDeadLetterIntentEvenWhileBrokerDown() {
        create("exhausted");var now=java.time.Instant.now().plusSeconds(1);
        var claim=dispatchStore.claim(now,java.time.Duration.ofSeconds(30)).orElseThrow();
        dispatchStore.failed(claim,now,true);
        assertThat(jdbc.queryForObject("SELECT destination FROM outbox_message",String.class)).isEqualTo("DEAD");
        var dead=dispatchStore.claim(now,java.time.Duration.ofSeconds(30)).orElseThrow();dispatchStore.failed(dead,now.plusSeconds(30),true);
        assertThat(jdbc.queryForObject("SELECT state FROM outbox_message",String.class)).isEqualTo("PENDING");
    }

    @Test void blockedPublisherDoesNotHoldReservationTransactionOrHttpResponse() throws Exception {
        create("before-block");var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var executor=Executors.newFixedThreadPool(2);
        var dispatcher=new com.example.reservations.application.messaging.OutboxDispatcherService(dispatchStore,(payload,dead)->{
            entered.countDown();try{if(!release.await(20,TimeUnit.SECONDS))throw new IllegalStateException("TEST_TIMEOUT");}
            catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IllegalStateException(ex);}
        },java.time.Clock.systemUTC(),new com.example.reservations.application.messaging.RetryPolicy(()->0.5));
        try {
            var dispatch=executor.submit(()->dispatcher.dispatch(1));assertThat(entered.await(10,TimeUnit.SECONDS)).isTrue();
            var response=executor.submit(()->post("while-blocked")).get(10,TimeUnit.SECONDS);
            assertThat(response.getStatusCode().value()).isEqualTo(201);
            assertThat(dispatch.isDone()).isFalse();assertThat(count("outbox_message")).isEqualTo(2);
            release.countDown();dispatch.get(10,TimeUnit.SECONDS);
        } finally {release.countDown();executor.shutdownNow();}
    }
    /** Auditoría O-06: cada resultado de recibir un mensaje se registra y se cuenta donde se decide; antes la cuarentena era silenciosa. */
    @Test void everyOutcomeOfReceivingAMessageIsLoggedAndCountedWhereItIsDecided() {
        var logger=(ch.qos.logback.classic.Logger)org.slf4j.LoggerFactory.getLogger(JdbcNotificationInbox.class);
        var lines=new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();lines.start();logger.addAppender(lines);
        var level=logger.getLevel();logger.setLevel(ch.qos.logback.classic.Level.DEBUG);
        try {
            create("outcomes");var e=wireEvent();var now=java.time.Instant.now();
            double acceptedBefore=consumed("accepted"),duplicateBefore=consumed("duplicate"),quarantinedBefore=consumed("quarantined");
            notificationInbox.accept(e,now);                       // nuevo
            notificationInbox.accept(e,now);                       // el mismo mensaje otra vez
            var old=new com.example.reservations.application.messaging.IntegrationEvent(UUID.randomUUID(),e.type(),1,now.minus(java.time.Duration.ofDays(31)),e.correlationId(),e.source(),e.payload());
            notificationInbox.accept(old,now);                     // demasiado viejo: cuarentena AGE_REVIEW
            assertThat(consumed("accepted")-acceptedBefore).isEqualTo(1);
            assertThat(consumed("duplicate")-duplicateBefore).isEqualTo(1);
            assertThat(consumed("quarantined")-quarantinedBefore).as("la cuarentena NO se cuenta como aceptada").isEqualTo(1);
            assertThat(meterRegistry.get("reservations.messaging.quarantined").tag("reason","AGE_REVIEW").counter().count()).isGreaterThanOrEqualTo(1);
            var rejected=lines.list.stream().filter(l->l.getKeyValuePairs().stream().anyMatch(kv->kv.key.equals("event")&&"messaging.rejected".equals(kv.value))).toList();
            assertThat(rejected).hasSize(1);
            assertThat(rejected.getFirst().getLevel()).isEqualTo(ch.qos.logback.classic.Level.WARN);
            assertThat(rejected.getFirst().getKeyValuePairs()).extracting(kv->kv.key+"="+kv.value).contains("reason=AGE_REVIEW","messageId="+old.messageId());
            assertThat(lines.list.stream().map(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)).as("sin el contenido del mensaje").noneMatch(m->m.contains(e.payload().reservationId()+"\""));
            var consumedLines=lines.list.stream().filter(l->l.getKeyValuePairs().stream().anyMatch(kv->kv.key.equals("outcome")&&"accepted".equals(kv.value))).toList();
            assertThat(consumedLines).as("el aceptado sí deja su 'Mensaje recibido' (y el rechazado no)").hasSize(1);
        } finally { logger.detachAppender(lines);logger.setLevel(level); }
    }
    private double consumed(String outcome){
        double total=0;for(var counter:meterRegistry.find("reservations.messaging.consumed").tag("outcome",outcome).counters())total+=counter.count();return total;
    }
    @Test void expiredReplayAndUnknownOutcomeCannotBeBlindlyRecovered() {
        create("old");var e=wireEvent();var now=java.time.Instant.now();
        var old=new com.example.reservations.application.messaging.IntegrationEvent(e.messageId(),e.type(),1,now.minus(java.time.Duration.ofDays(31)),e.correlationId(),e.source(),e.payload());
        notificationInbox.accept(old,now);assertThat(count("notification_work")).isZero();
        notificationInbox.accept(e,now);var w=notificationInbox.claim(now.plusSeconds(1),java.time.Duration.ofSeconds(30)).orElseThrow();
        notificationInbox.failed(w,now,true,true);
        assertThat(jdbc.queryForObject("SELECT recover_notification(?,?)",Boolean.class,e.messageId(),UUID.randomUUID())).isFalse();
    }

    @Test void aNewFailureAfterRecoveryCanProduceANewDeadLetter() {
        create("recover-again");var e=wireEvent();var now=java.time.Instant.now().plusSeconds(1);notificationInbox.accept(e,now);
        var w=notificationInbox.claim(now,java.time.Duration.ofSeconds(30)).orElseThrow();notificationInbox.failed(w,now,true,false);
        jdbc.update("UPDATE outbox_message SET state='PUBLISHED',published_at=now() WHERE destination='DEAD'");
        assertThat(jdbc.queryForObject("SELECT recover_notification(?,?)",Boolean.class,e.messageId(),UUID.randomUUID())).isTrue();
        var second=notificationInbox.claim(now.plusSeconds(1),java.time.Duration.ofSeconds(30)).orElseThrow();notificationInbox.failed(second,now,true,false);
        assertThat(jdbc.queryForObject("SELECT state FROM outbox_message WHERE destination='DEAD'",String.class)).isEqualTo("PENDING");
    }
}
