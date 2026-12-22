package com.example.reservations.infrastructure.adapter.out.airport;

import com.example.reservations.application.exception.ExternalCatalogException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import java.io.IOException;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class RestCityLookupClientTest {
    @Test void rejectsOversizedProviderBodyBeforeDeserializingIt() {
        server.expect(anything()).andRespond(withSuccess(" ".repeat(65537), MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                ex -> assertThat(ex.kind()).isEqualTo(INVALID_RESPONSE));
    }
    MockRestServiceServer server;
    RestCityLookupClient client;
    @BeforeEach void setup() {
        var builder = RestClient.builder().baseUrl("https://provider.example")
                .defaultHeader("X-API-Key", "test-secret");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new RestCityLookupClient(builder.build(), "/cities");
    }
    @AfterEach void verifyRequests() { server.verify(); }
    @Test void queriesRemoteAndMatchesTheActualCode() {
        server.expect(requestTo("https://provider.example/cities?airportCode=LIM"))
                .andExpect(method(HttpMethod.GET)).andExpect(header("X-API-Key", "test-secret"))
                .andRespond(withSuccess("{\"cities\":[{\"airportCode\":\"LIM\",\"name\":\"Lima\"}]}", MediaType.APPLICATION_JSON));
        assertThat(client.exists("LIM")).isTrue();
    }
    @ParameterizedTest @ValueSource(strings = {"", "null", "{}", "[]", "{\"cities\":null}", "{\"cities\":[]}",
            "{\"cities\":[{\"airportCode\":\"CUZ\",\"name\":\"Cusco\"}]}"})
    void successWithoutMatchingValuesMeansCityDoesNotExist(String body) {
        server.expect(anything()).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        assertThat(client.exists("LIM")).isFalse();
    }
    @ParameterizedTest @ValueSource(ints = {400, 401, 403, 404, 409, 429, 500, 502, 503})
    void distinguishesClientAndServerFailuresWithoutRetrying(int status) {
        server.expect(anything()).andRespond(withStatus(HttpStatusCode.valueOf(status)).body("secret provider diagnostic"));
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class, ex -> {
            assertThat(ex.kind()).isEqualTo(status < 500 ? CLIENT_ERROR : SERVER_ERROR);
            assertThat(ex.upstreamStatus()).isEqualTo(status);
            assertThat(ex.getMessage()).doesNotContain("secret", "test-secret");
            assertThat(ex.getCause()).isNull();
        });
    }
    @ParameterizedTest @ValueSource(strings = {"{", "{\"cities\":42}", "{\"cities\":[null]}",
            "{\"cities\":[{\"airportCode\":\"LIM\",\"name\":\"\"}]}"})
    void malformedResponseIsNotAnAbsentCity(String body) {
        server.expect(anything()).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                ex -> assertThat(ex.kind()).isEqualTo(INVALID_RESPONSE));
    }
    @ParameterizedTest @ValueSource(ints = {204, 301, 302})
    void rejectsUnexpectedStatus(int status) {
        server.expect(anything()).andRespond(withStatus(HttpStatusCode.valueOf(status)));
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                ex -> assertThat(ex.kind()).isEqualTo(INVALID_RESPONSE));
    }
    @Test void transportFailureIsDistinctAndNotRetried() {
        server.expect(anything()).andRespond(withException(new IOException("secret network diagnostic")));
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                ex -> assertThat(ex.kind()).isEqualTo(TRANSPORT));
    }
    @Test void rejectsMissingCodeBeforeTransport() {
        assertThatIllegalArgumentException().isThrownBy(() -> client.exists(" "));
        assertThatIllegalArgumentException().isThrownBy(() -> client.exists(null));
    }
}
