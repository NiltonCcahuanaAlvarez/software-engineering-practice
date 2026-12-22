package com.example.reservations.infrastructure.security;

import com.example.reservations.TestJwtConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(LocalDocumentationSecurityTest.DocumentationProbe.class)
@Import({SecurityConfiguration.class, TestJwtConfiguration.class, LocalDocumentationSecurityTest.DocumentationProbe.class})
@ActiveProfiles({"local", "prod"})
class ProductionDocumentationSecurityTest {
    @Autowired MockMvc mvc;
    @Test void productionOverridesLocalDocumentationException() throws Exception {
        for (String path : LocalDocumentationSecurityTest.paths()) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).header("Authorization", "Bearer " + TestJwtConfiguration.token("operator")))
                    .andExpect(status().isOk());
        }
    }
}
