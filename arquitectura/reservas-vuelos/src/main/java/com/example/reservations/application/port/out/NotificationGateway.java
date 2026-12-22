package com.example.reservations.application.port.out;
import com.example.reservations.domain.model.ReservationEvent;
/** Punto de extensión para el futuro worker outbox. */
public interface NotificationGateway { void notify(ReservationEvent event); }
