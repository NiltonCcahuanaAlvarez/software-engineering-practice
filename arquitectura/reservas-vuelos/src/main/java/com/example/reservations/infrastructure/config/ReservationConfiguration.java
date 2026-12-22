package com.example.reservations.infrastructure.config;
import com.example.reservations.infrastructure.adapter.out.airport.ConfiguredAirportCatalog;
import com.example.reservations.application.port.in.ReservationUseCases;
import com.example.reservations.application.port.out.*;
import com.example.reservations.application.service.ReservationService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.*;
import org.springframework.beans.factory.annotation.Value;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.stream.Collectors;
@Configuration(proxyBeanMethods = false)
@Import({AirportProviderConfiguration.class, AirportCacheConfiguration.class,
        com.example.reservations.infrastructure.resilience.ResilienceConfiguration.class})
public class ReservationConfiguration {
    @Bean @ConditionalOnMissingBean
    Clock reservationClock() { return Clock.systemUTC(); }
    @Bean @ConditionalOnMissingBean(AirportCatalog.class)
    AirportCatalog airportCatalog(@Value("${reservations.airports:}") String airports,
            org.springframework.beans.factory.ObjectProvider<com.example.reservations.infrastructure.adapter.out.airport.CityLookupClient> remote,
            org.springframework.beans.factory.ObjectProvider<AirportProviderProperties> settings, Clock clock,
            com.example.reservations.infrastructure.adapter.out.cache.AirportExistenceCache cache,
            com.example.reservations.infrastructure.resilience.ResilienceProperties resilience,
            org.springframework.beans.factory.ObjectProvider<io.micrometer.core.instrument.MeterRegistry> registries) {
        var client = remote.getIfAvailable();
        if (client != null) {
            var properties = settings.getObject();
            var metrics = registries.getIfAvailable(io.micrometer.core.instrument.simple.SimpleMeterRegistry::new);
            var stale = resilience.stale();
            var degraded = new com.example.reservations.infrastructure.resilience.DegradedResponses(metrics,
                    new com.example.reservations.infrastructure.resilience.ThrottledLog(
                            org.slf4j.LoggerFactory.getLogger("resilience.fallback"), Duration.ofMinutes(1)));
            // Caché → bulkhead (una plaza por llamada lógica) → reintentos → circuito → plazo → HTTP.
            return new com.example.reservations.infrastructure.adapter.out.airport.CachingAirportCatalog(
                    new com.example.reservations.infrastructure.adapter.out.airport.BoundedRemoteAirportCatalog(client, properties.maxConcurrent()), cache,
                    clock, stale.enabled() ? stale.ttl() : Duration.ZERO, stale.capacity(),
                    degraded::catalogStale);
        }
        return new ConfiguredAirportCatalog(Arrays.stream(airports.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet()));
    }
    @Bean
    com.example.reservations.application.service.AuthorizedReservationService reservationUseCases(ReservationStore store, BookingCatalog catalog,
                                           AirportCatalog airports, Clock clock, ActorProvider actors, IdentityAccess access, ReservationQueryPort queryPort,
                                           org.springframework.beans.factory.ObjectProvider<io.micrometer.core.instrument.MeterRegistry> registries) {
        var meters = registries.getIfAvailable(io.micrometer.core.instrument.simple.SimpleMeterRegistry::new);
        return new com.example.reservations.application.service.AuthorizedReservationService(
                new ReservationService(new com.example.reservations.infrastructure.observability.ObservedReservationStore(store, meters),
                        new com.example.reservations.infrastructure.observability.ObservedBookingCatalog(catalog), airports, clock, () -> actors.currentUserId()),
                new com.example.reservations.application.service.ListReservationsService(queryPort), actors, access);
    }
}
