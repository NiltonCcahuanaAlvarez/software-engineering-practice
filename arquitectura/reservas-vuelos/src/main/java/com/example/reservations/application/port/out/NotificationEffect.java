package com.example.reservations.application.port.out;
import com.example.reservations.application.messaging.IntegrationEvent;
/** Implementaciones deben ser idempotentes por messageId; no reintentar proveedores sin esa garantía. */
public interface NotificationEffect { void deliver(IntegrationEvent event); }
