package com.example.reservations.infrastructure.adapter.out.airport;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
class ConfiguredAirportCatalogTest {
    @Test void onlyAcceptsExplicitlyConfiguredAirportsAndCopiesInput() {
        Set<String> input = new HashSet<>(Set.of("LIM", "CUZ"));
        ConfiguredAirportCatalog catalog = new ConfiguredAirportCatalog(input);
        input.add("AQP");
        assertThat(catalog.exists("LIM")).isTrue();
        assertThat(catalog.exists("AQP")).isFalse();
        assertThat(new ConfiguredAirportCatalog(Set.of()).exists("LIM")).isFalse();
    }
}
