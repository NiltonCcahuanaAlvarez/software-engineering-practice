package com.example.reservations.infrastructure.config;

import com.example.reservations.infrastructure.adapter.out.airport.*;
import com.example.reservations.infrastructure.resilience.RequestBudget;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.protocol.HttpClientContext;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import com.example.reservations.infrastructure.resilience.ResilienceConfiguration;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "reservations.airport-provider", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(AirportProviderProperties.class)
@Import(ResilienceConfiguration.class)
public class AirportProviderConfiguration {
    @Bean(destroyMethod = "close") CloseableHttpClient airportHttpClient(AirportProviderProperties properties) {
        var connection = ConnectionConfig.custom()
                .setConnectTimeout(Timeout.of(properties.connectTimeout()))
                .setSocketTimeout(Timeout.of(properties.readTimeout())).build();
        var pool = PoolingHttpClientConnectionManagerBuilder.create()
                .setMaxConnTotal(properties.maxConcurrent()).setMaxConnPerRoute(properties.maxConcurrent())
                .setDefaultConnectionConfig(connection).build();
        // Los reintentos viven en RetryingCityLookupClient, donde se conoce la política y el presupuesto; no en el transporte.
        return HttpClients.custom().setConnectionManager(pool).disableAutomaticRetries().disableRedirectHandling().build();
    }

    /**
     * Cadena, del exterior al interior: reintentos → circuito → recorte por plazo → HTTP.
     * El bulkhead (BoundedRemoteAirportCatalog) y la caché envuelven esta cadena en ReservationConfiguration.
     */
    @Bean CityLookupClient cityLookupClient(CloseableHttpClient airportHttpClient, AirportProviderProperties properties,
                                            @Qualifier("catalogCircuitBreaker") CircuitBreaker breaker,
                                            @Qualifier("catalogRetry") Retry retry,
                                            org.springframework.beans.factory.ObjectProvider<io.micrometer.core.instrument.MeterRegistry> registries) {
        var factory = new HttpComponentsClientHttpRequestFactory(airportHttpClient);
        // El timeout de lectura de cada intento se recorta al plazo restante de la petición (si lo hay).
        factory.setHttpContextFactory((method, uri) -> {
            HttpClientContext context = HttpClientContext.create();
            Duration attempt = RequestBudget.currentAttemptTimeout();
            if (attempt != null) context.setRequestConfig(RequestConfig.custom().setResponseTimeout(Timeout.of(attempt)).build());
            return context;
        });
        RestClient client = RestClient.builder().baseUrl(properties.baseUrl().toString())
                .requestFactory(factory)
                // Auditoría O-08: el proveedor no recibía nada que lo enlazara con la reserva. Se envía SÓLO el UUID de la petición (sin datos);
                // fuera de una petición (arranque, ciclos) la correlación no es un UUID de petición y no se envía nada.
                .requestInterceptor((request, body, execution) -> {
                    com.example.reservations.infrastructure.logging.Correlation.currentUuid()
                            .ifPresent(id -> request.getHeaders().set(com.example.reservations.infrastructure.logging.Correlation.OUTBOUND_HEADER, id.toString()));
                    return execution.execute(request, body);
                })
                .defaultHeader(properties.authHeader(), properties.authValue()).build();
        CityLookupClient http = new RestCityLookupClient(client, properties.citiesPath());
        CityLookupClient budgeted = new BudgetedCityLookupClient(http, properties.readTimeout(),
                registries.getIfAvailable(io.micrometer.core.instrument.simple.SimpleMeterRegistry::new));
        return new RetryingCityLookupClient(new CircuitBreakingCityLookupClient(budgeted, breaker), retry);
    }
}
