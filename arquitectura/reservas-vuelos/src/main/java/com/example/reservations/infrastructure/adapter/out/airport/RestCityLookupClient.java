package com.example.reservations.infrastructure.adapter.out.airport;

import com.example.reservations.application.exception.ExternalCatalogException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.ResourceAccessException;
import java.util.Objects;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.*;

/** Contrato provisional: GET /cities?airportCode=LIM -> {"cities":[{"airportCode":"LIM","name":"Lima"}]}. */
public final class RestCityLookupClient implements CityLookupClient {
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper(
            com.fasterxml.jackson.core.JsonFactory.builder().streamReadConstraints(com.fasterxml.jackson.core.StreamReadConstraints.builder()
                    .maxNestingDepth(20).maxStringLength(65536).build()).build());
    private final RestClient client;
    private final String citiesPath;
    public RestCityLookupClient(RestClient client, String citiesPath) {
        this.client = Objects.requireNonNull(client);
        this.citiesPath = Objects.requireNonNull(citiesPath);
    }

    @Override public boolean exists(String airportCode) {
        if (airportCode == null || airportCode.isBlank()) throw new IllegalArgumentException("Código requerido");
        try {
            return Boolean.TRUE.equals(client.get()
                    .uri(builder -> builder.path(citiesPath).queryParam("airportCode", "{code}").build(airportCode))
                    .accept(MediaType.APPLICATION_JSON)
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        // En una búsqueda, un 404 puede significar una ruta mal configurada, no una ciudad ausente.
                        if (response.getStatusCode().is4xxClientError()) throw new ExternalCatalogException(CLIENT_ERROR, status);
                        if (response.getStatusCode().is5xxServerError()) throw new ExternalCatalogException(SERVER_ERROR, status);
                        if (status != 200) throw new ExternalCatalogException(INVALID_RESPONSE, status);
                        try {
                            byte[] bytes = response.getBody().readNBytes(65537);
                            if (bytes.length > 65536) throw new ExternalCatalogException(INVALID_RESPONSE, status);
                            if (bytes.length == 0) return false;
                            MediaType contentType = response.getHeaders().getContentType();
                            if (contentType == null || !MediaType.APPLICATION_JSON.isCompatibleWith(contentType))
                                throw new ExternalCatalogException(INVALID_RESPONSE, status);
                            return containsCity(JSON.readTree(bytes), airportCode);
                        } catch (com.fasterxml.jackson.core.JsonProcessingException | RestClientException ex) {
                            throw new ExternalCatalogException(INVALID_RESPONSE, status);
                        } catch (java.io.IOException ex) {
                            throw new ExternalCatalogException(TRANSPORT, status);
                        }
                    }));
        } catch (ResourceAccessException ex) {
            // No conservar URL, cabeceras, body ni causas que puedan incluir credenciales del proveedor.
            throw new ExternalCatalogException(TRANSPORT, null);
        } catch (RestClientException ex) {
            throw new ExternalCatalogException(INVALID_RESPONSE, null);
        }
    }

    private boolean containsCity(JsonNode body, String code) {
        if (body == null || body.isNull() || (body.isObject() && body.isEmpty()) || (body.isArray() && body.isEmpty())) return false;
        if (!body.isObject()) throw new ExternalCatalogException(INVALID_RESPONSE, 200);
        JsonNode cities = body.get("cities");
        if (cities == null || cities.isNull()) return false;
        if (!cities.isArray() || cities.size() > 100) throw new ExternalCatalogException(INVALID_RESPONSE, 200);
        boolean found = false;
        for (JsonNode city : cities) {
            if (!city.isObject() || !city.path("airportCode").isTextual() || city.path("airportCode").asText().isBlank()
                    || !city.path("name").isTextual() || city.path("name").asText().isBlank())
                throw new ExternalCatalogException(INVALID_RESPONSE, 200);
            found |= code.equals(city.path("airportCode").asText());
        }
        return found;
    }
}
