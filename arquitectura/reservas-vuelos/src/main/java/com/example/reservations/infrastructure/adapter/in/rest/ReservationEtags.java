package com.example.reservations.infrastructure.adapter.in.rest;
import com.example.reservations.domain.exception.VersionConflictException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import java.security.*;
import java.util.HexFormat;
@Component
public class ReservationEtags {
    public static final String PATTERN = "^\"[0-9]+-[a-f0-9]{64}\"$";
    private final ObjectMapper json;
    public ReservationEtags(ObjectMapper json) { this.json = json; }
    public String of(ReservaResponse response) {
        return hash(response, response.revision());
    }
    public String of(PaginaReservasResponse response) { return hash(response, "page"); }
    private String hash(Object response, String prefix) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(response));
            return "\"" + prefix + "-" + HexFormat.of().formatHex(hash) + "\"";
        } catch (NoSuchAlgorithmException | JsonProcessingException ex) {
            throw new IllegalStateException("No se pudo generar el ETag", ex);
        }
    }
    public boolean notModified(String ifNoneMatch, String current) {
        if (ifNoneMatch == null) return false;
        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        headers.setIfNoneMatch(ifNoneMatch);
        return headers.getIfNoneMatch().stream().anyMatch(tag -> tag.equals("*")
                || (tag.startsWith("W/") ? tag.substring(2) : tag).equals(current));
    }
    public void requireMatch(String header, ReservaResponse current) {
        if (header == null || !header.matches(PATTERN)) throw new IllegalArgumentException("If-Match inválido");
        if (!of(current).equals(header)) throw new VersionConflictException();
    }
}
