package com.example.reservations.infrastructure.security;
import com.example.reservations.TestJwtConfiguration;
import com.example.reservations.application.port.in.*;
import com.example.reservations.infrastructure.adapter.in.rest.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.mockito.Mockito.*;
import static com.example.reservations.TestJwtConfiguration.*;
import static com.example.reservations.TestFixtures.*;
@WebMvcTest(ReservationController.class)
@Import({SecurityConfiguration.class, TestJwtConfiguration.class, ReservationHttpMapper.class, ReservationEtags.class})
class SecurityHttpTest {
    @Autowired MockMvc mvc;
    @MockitoBean ReservationUseCases reservations;
    @MockitoBean ListReservationsUseCase listing;
    @Test void anonymousInvalidAndExpiredTokensCannotReachUseCases() throws Exception {
        mvc.perform(get("/api/v1/reservas/1")).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate","Bearer")).andExpect(header().string("Cache-Control","no-store"));
        for (String invalid : new String[]{"not-a-token",
                token("one","reservations:read",ISSUER,AUDIENCE,-300,pair()),
                token("one","reservations:read",ISSUER,AUDIENCE,3600,pair())}) {
            mvc.perform(get("/api/v1/reservas/1").header("Authorization","Bearer " + invalid))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.codigo").value("AUTENTICACION_REQUERIDA"));
        }
        verifyNoInteractions(reservations,listing);
    }
    @Test void signedTokenAllowsOnlyItsScopes() throws Exception {
        when(reservations.find(1L)).thenReturn(persisted());
        mvc.perform(get("/api/v1/reservas/1").header("Authorization","Bearer " + token("one"))).andExpect(status().isOk());
        String noScopes = TestJwtConfiguration.tokenWith("one", "", ISSUER,AUDIENCE,3600);
        mvc.perform(get("/api/v1/reservas/1").header("Authorization","Bearer " + noScopes)).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/metrics").header("Authorization","Bearer " + noScopes)).andExpect(status().isForbidden());
        verify(reservations,times(1)).find(1L);
    }
    @Test void wrongIssuerAudienceAndExpiryAreRejectedEvenWithCorrectSignature() throws Exception {
        for (String jwt : new String[]{TestJwtConfiguration.tokenWith("one","reservations:read","https://other.example",AUDIENCE,3600),
                TestJwtConfiguration.tokenWith("one","reservations:read",ISSUER,"other",3600),
                TestJwtConfiguration.tokenWith("one","reservations:read",ISSUER,AUDIENCE,-300)}) {
            mvc.perform(get("/api/v1/reservas/1").header("Authorization","Bearer " + jwt)).andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(reservations,listing);
    }
    @Test void oversizedBodiesAreRejectedBeforeController() throws Exception {
        mvc.perform(post("/api/v1/reservas").header("Authorization","Bearer " + token("one"))
                .contentType(MediaType.APPLICATION_JSON).content("x".repeat(65537))).andExpect(status().isPayloadTooLarge());
        verifyNoInteractions(reservations,listing);
    }
}
