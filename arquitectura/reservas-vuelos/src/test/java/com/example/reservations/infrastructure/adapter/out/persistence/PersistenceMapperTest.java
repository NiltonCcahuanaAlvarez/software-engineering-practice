package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.domain.model.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static com.example.reservations.TestFixtures.*;
import static org.assertj.core.api.Assertions.*;
class PersistenceMapperTest {
    final PersistenceMapper mapper = new PersistenceMapper();
    @Test void mapsEveryMasterInBothDirectionsWithOrderedLinks() {
        assertThat(mapper.toDomain(mapper.toJpa(usuario()))).isEqualTo(usuario());
        assertThat(mapper.toDomain(mapper.toJpa(pasajero(1)))).isEqualTo(pasajero(1));
        Segmento segment = segmento(1, "LIM", "CUZ");
        assertThat(mapper.toDomain(mapper.toJpa(segment))).isEqualTo(segment);
        Itinerario route = new Itinerario(1L, itinerario().precio(), "USD", List.of(
                new ItinerarioSegmento(segmento(2, "CUZ", "AQP"), 2), new ItinerarioSegmento(segment, 1)));
        ItinerarioJpa entity = mapper.toJpa(route);
        assertThat(mapper.toDomain(entity)).isEqualTo(route);
        assertThat(entity.segmentos.getFirst().id).isEqualTo(new ItinerarioSegmentoId(1L, 1L));
        assertThat(entity.segmentos.getFirst().itinerario).isSameAs(entity);
    }
    @Test void mapsReservationWithoutCopyingGeneratedIdOrVersion() {
        Reserva r = nueva("key");
        ReservaJpa entity = mapper.newEntity(r, mapper.toJpa(r.usuario()), mapper.toJpa(r.itinerario()), Set.of(mapper.toJpa(pasajero(1))));
        assertThat(entity.id).isNull(); assertThat(entity.version).isNull();
        entity.id = 1L; entity.version = 0L;
        assertThat(mapper.toDomain(entity)).isEqualTo(persisted());
        Reserva cancelled = persisted().cancelar();
        mapper.apply(cancelled, entity, entity.usuario, entity.itinerario, Set.copyOf(entity.pasajeros));
        assertThat(entity.estado).isEqualTo("CANCELADA");
        assertThat(entity.version).isZero();
        assertThat(entity.idempotencyKey).isEqualTo("key");
    }
    @Test void compositeKeyHasValueSemantics() {
        ItinerarioSegmentoId id = new ItinerarioSegmentoId(1L, 2L);
        assertThat(id).isEqualTo(id).isEqualTo(new ItinerarioSegmentoId(1L, 2L));
        assertThat(id.hashCode()).isEqualTo(new ItinerarioSegmentoId(1L, 2L).hashCode());
        assertThat(id).isNotEqualTo(null).isNotEqualTo("other")
                .isNotEqualTo(new ItinerarioSegmentoId(2L, 2L)).isNotEqualTo(new ItinerarioSegmentoId(1L, 3L));
    }
}
