package com.example.reservations.infrastructure.adapter.in.rest;

import com.example.reservations.application.port.in.ListReservationsUseCase;
import com.example.reservations.application.port.out.*;
import com.example.reservations.application.service.ReservationService;
import com.example.reservations.infrastructure.adapter.out.airport.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;
import java.time.*;
import java.util.*;
import static com.example.reservations.TestFixtures.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** POST -> controller -> caso de uso real -> cliente REST simulado; ninguna API externa real. */
class ExternalCityValidationTest {
    MockRestServiceServer server;
    MockMvc mvc;
    ReservationStore store;
    com.example.reservations.infrastructure.adapter.out.cache.MemoryAirportExistenceCache cache;
    @BeforeEach void setup() {
        var builder = RestClient.builder().baseUrl("https://provider.example");
        server = MockRestServiceServer.bindTo(builder).build();
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        cache = new com.example.reservations.infrastructure.adapter.out.cache.MemoryAirportExistenceCache(clock, Duration.ofMinutes(5), Duration.ofSeconds(30), 10);
        var airports = new CachingAirportCatalog(new BoundedRemoteAirportCatalog(new RestCityLookupClient(builder.build(), "/cities"), 2), cache);
        store = mock(ReservationStore.class);
        BookingCatalog catalog = mock(BookingCatalog.class);
        when(catalog.findUsuario(1L)).thenReturn(Optional.of(usuario()));
        when(catalog.findItinerario(1L)).thenReturn(Optional.of(itinerario()));
        when(catalog.findPasajeros(Set.of(1L))).thenReturn(List.of(pasajero(1)));
        var service = new ReservationService(store, catalog, airports, clock);
        var mapper = new ReservationHttpMapper();
        var json = new ObjectMapper().findAndRegisterModules();
        var controller = new ReservationController(service, mock(ListReservationsUseCase.class), mapper, new ReservationEtags(json));
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ReservationExceptionHandler(new org.springframework.beans.factory.support.StaticListableBeanFactory().getBeanProvider(io.micrometer.core.instrument.MeterRegistry.class))).build();
    }
    @AfterEach void verifyRequests() { server.verify(); }
    org.springframework.test.web.servlet.ResultActions create() throws Exception {
        return mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "client-key")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}"));
    }
    @Test void postChecksBothCitiesOnMissAndEmpty200MeansCityDoesNotExist() throws Exception {
        server.expect(requestTo("https://provider.example/cities?airportCode=LIM"))
                .andRespond(withSuccess("{\"cities\":[{\"airportCode\":\"LIM\",\"name\":\"Lima\"}]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://provider.example/cities?airportCode=CUZ"))
                .andRespond(withSuccess("{\"cities\":[]}", MediaType.APPLICATION_JSON));
        create().andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("SOLICITUD_INVALIDA"));
        verify(store, org.mockito.Mockito.never()).saveWithEvent(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.any());
    }
    @Test void failureWithoutCacheIs503AndNeverPersistsAnUnvalidatedReservation() throws Exception {
        server.expect(anything()).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE).body("private diagnostic"));
        create().andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.codigo").value("CATALOGO_NO_DISPONIBLE"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        verify(store, org.mockito.Mockito.never()).saveWithEvent(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.any());
    }
    @Test void validCacheHitsAllowPostWithoutCallingEitherRemoteLookup() throws Exception {
        cache.put("LIM", true); cache.put("CUZ", true);
        when(store.saveWithEvent(any(), eq(-1L), any())).thenReturn(persisted());
        create().andExpect(status().isCreated());
        verify(store).saveWithEvent(any(), eq(-1L), any());
    }
    @Test void upstream401OnMissDoesNotBecomeAUserError() throws Exception {
        server.expect(anything()).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        create().andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.codigo").value("CATALOGO_NO_DISPONIBLE"));
        verify(store, org.mockito.Mockito.never()).saveWithEvent(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.any());
    }
}
