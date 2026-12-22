package com.example.reservations.application.port.out;
/** Identidad validada por infraestructura; no acepta IDs proporcionados por el consumidor. */
public interface ActorProvider { long currentUserId(); }
