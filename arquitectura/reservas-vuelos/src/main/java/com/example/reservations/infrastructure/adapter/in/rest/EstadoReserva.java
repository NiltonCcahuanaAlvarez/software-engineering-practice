package com.example.reservations.infrastructure.adapter.in.rest;
import io.swagger.v3.oas.annotations.media.Schema;
@Schema(name = "EstadoReserva", enumAsRef = true)
public enum EstadoReserva { ACTIVA, CANCELADA }
