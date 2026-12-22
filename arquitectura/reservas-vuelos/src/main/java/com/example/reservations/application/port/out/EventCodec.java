package com.example.reservations.application.port.out;
import com.example.reservations.application.messaging.IntegrationEvent;
public interface EventCodec {
    IntegrationEvent decode(byte[] payload);
    String encode(IntegrationEvent event);
    String tombstone(byte[] untrusted);
}
