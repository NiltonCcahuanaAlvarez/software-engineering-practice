package com.example.reservations.application.port.out;
public interface EventPublicationPort { void publish(String payload, boolean deadLetter); }
