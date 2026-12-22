package com.example.reservations.infrastructure.config;
import com.example.reservations.application.port.in.ReservationUseCases;
import com.example.reservations.application.port.out.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import java.time.Clock;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;
class ReservationConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ReservationConfiguration.class)
            .withBean(ReservationStore.class, () -> mock(ReservationStore.class))
            .withBean(ActorProvider.class, () -> () -> 1L)
            .withBean(IdentityAccess.class, () -> mock(IdentityAccess.class))
            .withBean(ReservationQueryPort.class, () -> mock(ReservationQueryPort.class))
            .withBean(BookingCatalog.class, () -> mock(BookingCatalog.class));
    @Test void wiresServiceAndAnExplicitAirportCatalog() {
        runner.withPropertyValues("reservations.airports= LIM,CUZ, ,LIM").run(context -> {
            assertThat(context).hasSingleBean(ReservationUseCases.class).hasSingleBean(Clock.class);
            assertThat(context.getBean(AirportCatalog.class).exists("LIM")).isTrue();
            assertThat(context.getBean(AirportCatalog.class).exists("CUZ")).isTrue();
            assertThat(context.getBean(AirportCatalog.class).exists("AQP")).isFalse();
        });
    }
    @Test void emptyCatalogFailsClosedAndExternalImplementationCanReplaceIt() {
        runner.run(context -> assertThat(context.getBean(AirportCatalog.class).exists("LIM")).isFalse());
        AirportCatalog external = code -> code.equals("AQP");
        runner.withBean(AirportCatalog.class, () -> external).run(context ->
                assertThat(context.getBean(AirportCatalog.class)).isSameAs(external));
    }
    @Test void enabledProviderWiresRemoteFirstAdapterInsteadOfLocalAllowlist() {
        runner.withPropertyValues("reservations.airport-provider.enabled=true",
                "reservations.airport-provider.base-url=https://provider.example",
                "reservations.airport-provider.auth-value=test-token", "reservations.airports=LIM")
                .run(context -> assertThat(context.getBean(AirportCatalog.class))
                        .isInstanceOf(com.example.reservations.infrastructure.adapter.out.airport.CachingAirportCatalog.class));
    }
}
