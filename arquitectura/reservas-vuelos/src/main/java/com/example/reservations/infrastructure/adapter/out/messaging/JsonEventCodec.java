package com.example.reservations.infrastructure.adapter.out.messaging;
import com.example.reservations.application.messaging.IntegrationEvent;
import com.example.reservations.application.port.out.EventCodec;
import com.fasterxml.jackson.databind.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
public final class JsonEventCodec implements EventCodec {
    private final ObjectMapper json;
    public JsonEventCodec(ObjectMapper mapper) { json=mapper.copy().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES); }
    @Override public IntegrationEvent decode(byte[] data) {
        if(data.length>16384)throw new IllegalArgumentException("INVALID_EVENT");
        try { return json.readValue(data,IntegrationEvent.class); }
        catch(Exception ex) { throw new IllegalArgumentException("INVALID_EVENT"); }
    }
    @Override public String encode(IntegrationEvent e) {
        try { return json.writeValueAsString(e); } catch(Exception ex) { throw new IllegalArgumentException("INVALID_EVENT"); }
    }
    @Override public String tombstone(byte[] bytes) {
        try { return "{\"failureCode\":\"INVALID_EVENT\",\"sha256\":\""+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))+"\"}"; }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
