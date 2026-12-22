package com.example.reservations.domain.exception;
public class ReferenceNotFoundException extends RuntimeException {
    private final String resourceType;
    public ReferenceNotFoundException(String type, Object id) {
        super("Referencia inexistente: " + type + " " + id);
        resourceType = type;
    }
    public String resourceType() { return resourceType; }
}
