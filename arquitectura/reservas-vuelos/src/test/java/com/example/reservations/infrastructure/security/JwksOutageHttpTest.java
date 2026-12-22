package com.example.reservations.infrastructure.security;
import com.example.reservations.application.port.in.ListReservationsUseCase;
import com.example.reservations.application.port.in.ReservationUseCases;
import com.example.reservations.infrastructure.adapter.in.rest.ReservationController;
import com.example.reservations.infrastructure.adapter.in.rest.ReservationEtags;
import com.example.reservations.infrastructure.adapter.in.rest.ReservationHttpMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Auditoría H3: un emisor caído no es un token inválido. */
@WebMvcTest(ReservationController.class)
@Import({ReservationHttpMapper.class, ReservationEtags.class,
        com.example.reservations.infrastructure.config.RestJsonConfiguration.class, SecurityConfiguration.class})
class JwksOutageHttpTest {
    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean ReservationUseCases reservations;
    @MockitoBean ListReservationsUseCase listing;

    @Test void anIdentityProviderFailureIsUnavailableWithRetryAfterNotAnInternalErrorNorAnInvalidToken() throws Exception {
        when(decoder.decode("t")).thenThrow(new JwtException("An error occurred while attempting to decode the Jwt: Couldn't retrieve remote JWK set: https://secret-idp.example/keys"));
        var result = mvc.perform(get("/api/v1/reservas/1").header("Authorization", "Bearer t"))
                .andExpect(status().isServiceUnavailable()).andExpect(header().string("Retry-After", "5"))
                .andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("$.codigo").value("SERVICIO_NO_DISPONIBLE"))
                .andExpect(content().contentTypeCompatibleWith("application/problem+json")).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("secret-idp", "JWK");
    }

    @Test void aGenuinelyInvalidTokenIsStillUnauthorized() throws Exception {
        when(decoder.decode("bad")).thenThrow(new BadJwtException("Signed JWT rejected"));
        mvc.perform(get("/api/v1/reservas/1").header("Authorization", "Bearer bad"))
                .andExpect(status().isUnauthorized()).andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(header().doesNotExist("Retry-After")).andExpect(jsonPath("$.codigo").value("AUTENTICACION_REQUERIDA"));
    }

    @Test void noTokenIsStillUnauthorized() throws Exception {
        mvc.perform(get("/api/v1/reservas/1")).andExpect(status().isUnauthorized());
    }
}
