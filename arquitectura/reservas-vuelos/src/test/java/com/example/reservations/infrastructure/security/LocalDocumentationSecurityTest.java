package com.example.reservations.infrastructure.security;

import com.example.reservations.TestJwtConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(LocalDocumentationSecurityTest.DocumentationProbe.class)
@Import({SecurityConfiguration.class, TestJwtConfiguration.class, LocalDocumentationSecurityTest.DocumentationProbe.class})
@ActiveProfiles("local")
class LocalDocumentationSecurityTest {
    @Autowired MockMvc mvc;
    @Test void documentationIsPublicOnlyForReads() throws Exception {
        for (String path : paths()) {
            mvc.perform(get(path)).andExpect(status().isOk());
            mvc.perform(head(path)).andExpect(status().isOk());
            mvc.perform(post(path)).andExpect(status().isUnauthorized());
        }
    }
    @Test void reservationsAndMetricsStillRequireAuthentication() throws Exception {
        for (String path : new String[]{"/api/v1/reservas", "/api/v1/reservas/1", "/actuator/metrics"})
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/reservas")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/reservas/1")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/v1/reservas/1")).andExpect(status().isUnauthorized());
    }
    static String[] paths() {
        return new String[]{"/swagger-ui.html", "/swagger-ui/index.html", "/swagger-ui/swagger-ui.css",
                "/v3/api-docs", "/v3/api-docs/swagger-config", "/v3/api-docs.yaml"};
    }
    // Aísla las reglas de acceso de la generación de documentación, cubierta por integración.
    @RestController
    static class DocumentationProbe {
        @GetMapping({"/swagger-ui.html", "/swagger-ui/index.html", "/swagger-ui/swagger-ui.css",
                "/v3/api-docs", "/v3/api-docs/swagger-config", "/v3/api-docs.yaml"})
        String document() { return "documentation"; }
    }
}
