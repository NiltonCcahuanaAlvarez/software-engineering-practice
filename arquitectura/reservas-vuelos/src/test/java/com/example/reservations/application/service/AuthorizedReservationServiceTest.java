package com.example.reservations.application.service;
import com.example.reservations.application.port.in.*;
import com.example.reservations.application.port.out.*;
import com.example.reservations.application.exception.ForbiddenOperationException;
import com.example.reservations.domain.exception.*;
import com.example.reservations.domain.model.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.example.reservations.TestFixtures.*;
class AuthorizedReservationServiceTest {
    ReservationUseCases core = mock(ReservationUseCases.class);
    ListReservationsUseCase list = mock(ListReservationsUseCase.class);
    IdentityAccess access = mock(IdentityAccess.class);
    AuthorizedReservationService service = new AuthorizedReservationService(core, list, () -> 2L, access);
    @Test void foreignResourceIsHiddenAndCannotBeModifiedOrCancelled() {
        when(core.find(1L)).thenReturn(persisted());
        assertThatThrownBy(() -> service.find(1L)).isInstanceOf(ReservationNotFoundException.class);
        assertThatThrownBy(() -> service.modify(1L,0,datos())).isInstanceOf(ReservationNotFoundException.class);
        assertThatThrownBy(() -> service.cancel(1L,0)).isInstanceOf(ReservationNotFoundException.class);
        verify(core, never()).modify(any(),anyLong(),any()); verify(core,never()).cancel(any(),anyLong());
    }
    @Test void userFromBodyCannotImpersonateAnotherUser() {
        assertThatThrownBy(() -> service.create(datos(), "key")).isInstanceOf(ForbiddenOperationException.class);
        verifyNoInteractions(core,access);
    }
    @Test void passengersRequireAnExplicitGrantBeforeAnyCreation() {
        var own = new DatosReserva(2L,1L,Set.of(1L));
        assertThatThrownBy(() -> service.create(own,"key")).isInstanceOf(ReferenceNotFoundException.class);
        verifyNoInteractions(core);
        when(access.canUsePassengers(2L, Set.of(1L))).thenReturn(true);
        service.create(own,"key"); verify(core).create(own,"key");
    }
    @Test void listingCannotEscapeOwnerFilterEvenWithoutAnExplicitFilter() {
        service.list(new ReservationQuery(null,null,20,null));
        verify(list).list(new ReservationQuery(2L,null,20,null));
        assertThatThrownBy(() -> service.list(new ReservationQuery(1L,null,20,null))).isInstanceOf(ForbiddenOperationException.class);
        verifyNoMoreInteractions(list);
    }
    @Test void ownerCanModifyButCannotReassignOwnership() {
        service = new AuthorizedReservationService(core,list,()->1L,access);
        when(core.find(1L)).thenReturn(persisted());
        when(access.canUsePassengers(1L,Set.of(1L))).thenReturn(true);
        service.modify(1L,0,datos()); service.cancel(1L,0);
        verify(core).modify(1L,0,datos()); verify(core).cancel(1L,0);
        assertThatThrownBy(() -> service.modify(1L,0,new DatosReserva(2L,1L,Set.of(1L)))).isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> persisted().modificar(new Usuario(2L),itinerario(),List.of(pasajero(1)))).isInstanceOf(DomainException.class);
    }
}
