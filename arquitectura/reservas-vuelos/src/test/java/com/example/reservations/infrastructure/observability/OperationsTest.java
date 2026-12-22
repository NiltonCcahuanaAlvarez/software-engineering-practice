package com.example.reservations.infrastructure.observability;
import org.junit.jupiter.api.Test;
import java.util.Set;
import static org.assertj.core.api.Assertions.*;

/** La operación de negocio es una etiqueta de conjunto CERRADO: nada que dependa de un id o de una ruta inexistente. */
class OperationsTest {
    @Test void everyBusinessOperationHasItsName() {
        assertThat(Operations.of("POST", "/api/v1/reservas")).isEqualTo("create");
        assertThat(Operations.of("GET", "/api/v1/reservas")).isEqualTo("list");
        assertThat(Operations.of("GET", "/api/v1/reservas/{reservaId}")).isEqualTo("find");
        assertThat(Operations.of("GET", "/api/v1/reservas/{id}")).isEqualTo("find");
        assertThat(Operations.of("PUT", "/api/v1/reservas/{reservaId}")).isEqualTo("modify");
        assertThat(Operations.of("DELETE", "/api/v1/reservas/{reservaId}")).isEqualTo("cancel");
    }
    @Test void anythingElseIsOtherAndTheSetNeverGrows() {
        Set<String> closed = Set.of("create", "list", "find", "modify", "cancel", "other");
        String[] methods = {"GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS", "HEAD", null, "TRACE"};
        String[] routes = {null, "", "/", "/actuator/prometheus", "/api/v1/reservas/123456", "/api/v1/reservas/{a}/{b}", "/api/v1/otra", "/api/v1/reservas/", "/no/existe/{id}"};
        for (String method : methods) for (String route : routes) assertThat(closed).contains(Operations.of(method, route));
        assertThat(Operations.of("POST", "/api/v1/reservas/{reservaId}")).isEqualTo("other");
        assertThat(Operations.of("PATCH", "/api/v1/reservas")).isEqualTo("other");
        assertThat(Operations.of("GET", "/api/v1/reservas/123456")).as("una ruta con el id crudo no es una plantilla").isEqualTo("other");
    }
}
