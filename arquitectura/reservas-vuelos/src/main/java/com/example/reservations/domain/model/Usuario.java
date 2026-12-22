package com.example.reservations.domain.model;
public record Usuario(Long id) { public Usuario { Reglas.id(id); } }
