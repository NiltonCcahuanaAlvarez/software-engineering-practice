package com.example.reservations.application.port.in;
public interface ListReservationsUseCase {
    ReservationPage list(ReservationQuery query);
}
