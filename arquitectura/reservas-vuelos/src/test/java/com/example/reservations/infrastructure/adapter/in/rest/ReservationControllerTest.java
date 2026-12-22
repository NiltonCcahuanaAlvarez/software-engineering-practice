package com.example.reservations.infrastructure.adapter.in.rest;
import com.example.reservations.application.port.in.*;
import com.example.reservations.domain.exception.*;
import com.example.reservations.domain.model.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.util.*;
import static com.example.reservations.TestFixtures.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(ReservationController.class)
@Import({ReservationHttpMapper.class, ReservationEtags.class,
        com.example.reservations.infrastructure.config.RestJsonConfiguration.class,
        com.example.reservations.infrastructure.security.SecurityConfiguration.class})
@org.springframework.security.test.context.support.WithMockUser(authorities = {"SCOPE_reservations:read", "SCOPE_reservations:write"})
class ReservationControllerTest {
    @Test void conditionalGetStillReadsOriginAndNeverAuthorizesStorage() throws Exception {
        when(reservations.find(1L)).thenReturn(persisted(), persisted(), persisted().cancelar());
        mvc.perform(get("/api/v1/reservas/1").header("If-None-Match", "W/" + tag(persisted())))
                .andExpect(status().isNotModified()).andExpect(content().string(""))
                .andExpect(header().string("Cache-Control", "no-store")).andExpect(header().string("ETag", tag(persisted())));
        mvc.perform(get("/api/v1/reservas/1").header("If-None-Match", "\"other\", " + tag(persisted())))
                .andExpect(status().isNotModified());
        mvc.perform(get("/api/v1/reservas/1").header("If-None-Match", tag(persisted())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("CANCELADA"));
        verify(reservations, times(3)).find(1L);
    }
    @Test void conditionalListSupports304ButNeverCachesPassengers() throws Exception {
        when(listing.list(any())).thenReturn(new ReservationPage(List.of(persisted()), null));
        var response = mvc.perform(get("/api/v1/reservas")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andReturn();
        mvc.perform(get("/api/v1/reservas").header("If-None-Match", response.getResponse().getHeader("ETag")))
                .andExpect(status().isNotModified()).andExpect(content().string(""))
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(listing, times(2)).list(any());
    }
    @Test void wildcardRequiresAnExistingResource() throws Exception {
        when(reservations.find(1L)).thenReturn(persisted());
        mvc.perform(get("/api/v1/reservas/1").header("If-None-Match", "*")).andExpect(status().isNotModified());
        when(reservations.find(2L)).thenThrow(new ReservationNotFoundException(2L));
        mvc.perform(get("/api/v1/reservas/2").header("If-None-Match", "*")).andExpect(status().isNotFound());
    }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ReservationEtags etags;
    @Autowired ReservationHttpMapper mapper;
    @MockitoBean ReservationUseCases reservations;
    @MockitoBean ListReservationsUseCase listing;
    final String body = "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}";
    final String modifyBody = "{\"itinerarioId\":\"1\",\"pasajeroIds\":[\"2\"]}";
    String tag(Reserva r) { return etags.of(mapper.toResponse(r)); }
    @Test void createsDtoWithLocationAndEtagAndPassesClientKey() throws Exception {
        when(reservations.create(datos(), "client-key")).thenReturn(persisted());
        mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "client-key")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(header().string("Location", "/api/v1/reservas/1"))
                .andExpect(header().string("ETag", tag(persisted())))
                .andExpect(jsonPath("$.id").value("1"))
                .andExpect(jsonPath("$.itinerario.precio.importe").value("100.00"))
                .andExpect(jsonPath("$.itinerario.segmentos[0].fechaVuelo").value("2031-01-01T10:00:00Z"))
                .andExpect(jsonPath("$.version").doesNotExist()).andExpect(jsonPath("$.idempotencyKey").doesNotExist());
        verify(reservations).create(datos(), "client-key");
    }
    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"usuarioId\":null,\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}",
            "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[]}",
            "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\",\"1\"]}",
            "{\"usuarioId\":\" \",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}",
            "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[null]}",
            "{\"usuarioId\":1,\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}",
            "{\"usuarioId\":true,\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}",
            "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[1.5]}",
            "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"],\"extra\":true}", "{"})
    void invalidBodiesNeverReachPorts(String invalid) throws Exception {
        mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400)).andExpect(jsonPath("$.codigo").value("SOLICITUD_INVALIDA"))
                .andExpect(jsonPath("$.instance").value("/api/v1/reservas"));
        verifyNoInteractions(reservations, listing);
    }
    @Test void keyIsRequiredAndValidatedBeforePort() throws Exception {
        mvc.perform(post("/api/v1/reservas").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        for (String key : List.of("", "bad key", "a".repeat(101))) {
            mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(reservations, listing);
    }
    @Test void duplicateKeyIs409WithoutLeakingExceptionDetails() throws Exception {
        when(reservations.create(any(), anyString())).thenThrow(new DuplicateReservationException());
        mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("CLAVE_IDEMPOTENCIA_UTILIZADA"));
    }
    @Test void getsDtoAndNotFoundAsProblem() throws Exception {
        when(reservations.find(1L)).thenReturn(persisted());
        mvc.perform(get("/api/v1/reservas/1")).andExpect(status().isOk())
                .andExpect(header().string("ETag", tag(persisted()))).andExpect(jsonPath("$.estado").value("ACTIVA"));
        when(reservations.find(2L)).thenThrow(new ReservationNotFoundException(2L));
        mvc.perform(get("/api/v1/reservas/2")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("RECURSO_NO_ENCONTRADO"));
    }
    @Test void listsWithDefaultsAndFilters() throws Exception {
        when(listing.list(new ReservationQuery(null, null, 20, null))).thenReturn(new ReservationPage(List.of(), null));
        mvc.perform(get("/api/v1/reservas")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.siguienteCursor").value(org.hamcrest.Matchers.nullValue()));
        when(listing.list(new ReservationQuery(1L, Reserva.Estado.ACTIVA, 5, "abc")))
                .thenReturn(new ReservationPage(List.of(persisted()), "next"));
        mvc.perform(get("/api/v1/reservas").param("usuarioId", "1").param("estado", "ACTIVA").param("limite", "5").param("cursor", "abc"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.siguienteCursor").value("next"));
    }
    @Test void rejectsInvalidQueryAndIdsBeforePorts() throws Exception {
        for (String limit : List.of("0", "101", "bad")) {
            mvc.perform(get("/api/v1/reservas").param("limite", limit)).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/v1/reservas").param("estado", "CONFIRMADA")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/reservas").param("cursor", "")).andExpect(status().isBadRequest());
        for (String id : List.of("0", "-1", "999999999999999999999999", "abc", "01")) {
            mvc.perform(get("/api/v1/reservas/" + id)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(reservations, listing);
    }
    @Test void translatesIfMatchIntoExpectedVersionAndPreservesOwner() throws Exception {
        Reserva changed = persisted().modificar(usuario(), itinerario(), List.of(pasajero(2)));
        when(reservations.find(1L)).thenReturn(persisted());
        when(reservations.modify(1L, 0, new DatosReserva(1L, 1L, Set.of(2L)))).thenReturn(changed);
        mvc.perform(put("/api/v1/reservas/1").header("If-Match", tag(persisted())).contentType(MediaType.APPLICATION_JSON).content(modifyBody))
                .andExpect(status().isOk()).andExpect(header().string("ETag", tag(changed))).andExpect(jsonPath("$.revision").value("1"));
        verify(reservations).modify(1L, 0, new DatosReserva(1L, 1L, Set.of(2L)));
    }
    @Test void staleTagAndAtomicRaceBothReturn409() throws Exception {
        when(reservations.find(1L)).thenReturn(persisted());
        mvc.perform(put("/api/v1/reservas/1").header("If-Match", tag(persisted().cancelar())).contentType(MediaType.APPLICATION_JSON).content(modifyBody))
                .andExpect(status().isConflict());
        verify(reservations, never()).modify(anyLong(), anyLong(), any());
        when(reservations.modify(anyLong(), anyLong(), any())).thenThrow(new VersionConflictException());
        mvc.perform(put("/api/v1/reservas/1").header("If-Match", tag(persisted())).contentType(MediaType.APPLICATION_JSON).content(modifyBody))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("REVISION_DESACTUALIZADA"));
    }
    @Test void missingWeakWildcardAndMultipleEtagsAreRejectedBeforeUseCases() throws Exception {
        mvc.perform(delete("/api/v1/reservas/1")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/reservas/1").contentType(MediaType.APPLICATION_JSON).content(modifyBody)).andExpect(status().isBadRequest());
        for (String value : List.of("*", "W/" + tag(persisted()), "invalid", tag(persisted()) + "," + tag(persisted()))) {
            mvc.perform(delete("/api/v1/reservas/1").header("If-Match", value)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(reservations, listing);
    }
    @Test void cancelReturnsCancelledDtoAndNewEtag() throws Exception {
        when(reservations.find(1L)).thenReturn(persisted());
        when(reservations.cancel(1L, 0)).thenReturn(persisted().cancelar());
        mvc.perform(delete("/api/v1/reservas/1").header("If-Match", tag(persisted())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("CANCELADA"))
                .andExpect(header().string("ETag", tag(persisted().cancelar())));
        verify(reservations).cancel(1L, 0);
    }
    @Test void mapsActualCoreExceptionTypesAndSanitizesUnexpectedFailures() throws Exception {
        for (RuntimeException failure : List.of(new DomainException("internal detail"),
                new UnknownAirportException("secret"), new ReferenceNotFoundException("usuario", 9L))) {
            doThrow(failure).when(reservations).create(any(), anyString());
            mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        doThrow(new ReferenceNotFoundException("pasajeros", 9L)).when(reservations).create(any(), anyString());
        mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
        when(reservations.find(1L)).thenReturn(persisted());
        when(reservations.modify(anyLong(), anyLong(), any())).thenThrow(new ReservationNotModifiableException());
        mvc.perform(put("/api/v1/reservas/1").header("If-Match", tag(persisted())).contentType(MediaType.APPLICATION_JSON).content(modifyBody))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("RESERVA_CANCELADA"));
        doThrow(new RuntimeException("SELECT password FROM secret_table")).when(reservations).find(1L);
        var result = mvc.perform(get("/api/v1/reservas/1")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.codigo").value("ERROR_INTERNO")).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("password", "secret_table", "stackTrace");
    }
    @Test void unavailabilityResponsesTellTheClientWhenToRetry() throws Exception {
        record Case(RuntimeException failure, String code, String retryAfter) {}
        var cases = List.of(
                new Case(new com.example.reservations.application.exception.ExternalCatalogException(
                        com.example.reservations.application.exception.ExternalCatalogException.Kind.CIRCUIT_OPEN, null), "CATALOGO_NO_DISPONIBLE", "30"),
                new Case(new com.example.reservations.application.exception.ExternalCatalogException(
                        com.example.reservations.application.exception.ExternalCatalogException.Kind.DEADLINE, null), "CATALOGO_NO_DISPONIBLE", "5"),
                new Case(new com.example.reservations.application.exception.ExternalCatalogException(
                        com.example.reservations.application.exception.ExternalCatalogException.Kind.TRANSPORT, null), "CATALOGO_NO_DISPONIBLE", "5"),
                new Case(new com.example.reservations.infrastructure.resilience.DeadlineExceededException(), "PLAZO_AGOTADO", "5"),
                new Case(new com.example.reservations.domain.exception.PersistenceException(new RuntimeException("db")), "SERVICIO_NO_DISPONIBLE", "5"));
        for (var c : cases) {
            doThrow(c.failure()).when(reservations).create(any(), anyString());
            mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.codigo").value(c.code()))
                    .andExpect(header().string("Retry-After", c.retryAfter())).andExpect(header().string("Cache-Control", "no-store"));
        }
    }
    @Test void databaseAvailabilityFailuresOnReadsAreUnavailableNotInternalErrors() throws Exception {
        var availability = List.<RuntimeException>of(
                new org.springframework.dao.QueryTimeoutException("SELECT secret FROM reserva"),
                new org.springframework.jdbc.CannotGetJdbcConnectionException("pool exhausted"),
                new org.springframework.dao.DataAccessResourceFailureException("connection reset"),
                new org.springframework.dao.CannotAcquireLockException("lock timeout"),
                new org.springframework.transaction.CannotCreateTransactionException("could not open EntityManager"),
                new org.springframework.transaction.TransactionTimedOutException("tx timeout"),
                // El tope de 1 s de la transacción visto por Hibernate (no por Spring): medido como un 500 en la ráfaga de H10.
                new org.hibernate.TransactionException("transaction timeout expired"),
                // Conexión cortada a mitad de una consulta (reinicio de PostgreSQL): llega como JpaSystemException sin tipo útil.
                new org.springframework.orm.jpa.JpaSystemException(new RuntimeException("could not execute query",
                        new java.sql.SQLException("An I/O error occurred while sending to the backend", "08006"))));
        for (RuntimeException failure : availability) {
            doThrow(failure).when(reservations).find(1L);
            var result = mvc.perform(get("/api/v1/reservas/1")).andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.codigo").value("SERVICIO_NO_DISPONIBLE")).andExpect(header().string("Retry-After", "5"))
                    .andExpect(header().string("Cache-Control", "no-store")).andReturn();
            assertThat(result.getResponse().getContentAsString()).doesNotContain("SELECT", "secret", "pool exhausted");
        }
        // Un defecto real (SQL inválido, violación de integridad) sigue siendo un 500: no se esconde detrás de un 503.
        for (RuntimeException defect : List.<RuntimeException>of(
                new org.springframework.jdbc.BadSqlGrammarException("t", "SELECT x", new java.sql.SQLException("boom")),
                new org.springframework.dao.DataIntegrityViolationException("dup"),
                new org.springframework.orm.jpa.JpaSystemException(new RuntimeException("could not execute query",
                        new java.sql.SQLException("syntax error", "42601"))))) {
            doThrow(defect).when(reservations).find(1L);
            mvc.perform(get("/api/v1/reservas/1")).andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.codigo").value("ERROR_INTERNO")).andExpect(header().doesNotExist("Retry-After"));
        }
    }
    @Test void permanentCatalogFailuresAre503WithoutRetryAfter() throws Exception {
        for (var failure : List.of(
                new com.example.reservations.application.exception.ExternalCatalogException(
                        com.example.reservations.application.exception.ExternalCatalogException.Kind.CLIENT_ERROR, 401),
                new com.example.reservations.application.exception.ExternalCatalogException(
                        com.example.reservations.application.exception.ExternalCatalogException.Kind.INVALID_RESPONSE, 200))) {
            doThrow(failure).when(reservations).create(any(), anyString());
            mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.codigo").value("CATALOGO_NO_DISPONIBLE"))
                    .andExpect(header().doesNotExist("Retry-After"));
        }
    }
    @Test void protocolErrorsAlsoUseProblemDetail() throws Exception {
        mvc.perform(post("/api/v1/reservas").contentType(MediaType.TEXT_PLAIN).content("bad"))
                .andExpect(status().isUnsupportedMediaType()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(patch("/api/v1/reservas/1")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        mvc.perform(get("/api/v1/no-existe")).andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }
    @Test void etagCoversSharedDataAndResourceIdentityNotOnlyVersion() {
        Reserva base = persisted();
        Reserva other = new Reserva(2L, base.usuario(), base.itinerario(), base.pasajeros(), "other", base.estado(), 0);
        Itinerario priceChanged = new Itinerario(base.itinerario().id(), new java.math.BigDecimal("101.00"), "PEN", base.itinerario().segmentos());
        Reserva reprChanged = new Reserva(1L, base.usuario(), priceChanged, base.pasajeros(), "key", base.estado(), 0);
        assertThat(tag(base)).isNotEqualTo(tag(other)).isNotEqualTo(tag(reprChanged));
    }
}
