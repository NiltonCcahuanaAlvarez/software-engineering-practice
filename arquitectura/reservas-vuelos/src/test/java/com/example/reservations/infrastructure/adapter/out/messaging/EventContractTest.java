package com.example.reservations.infrastructure.adapter.out.messaging;
import com.example.reservations.application.messaging.IntegrationEvent;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
class EventContractTest {
    final JsonEventCodec codec=new JsonEventCodec(JsonMapper.builder().findAndAddModules().build());
    IntegrationEvent event(int version){return new IntegrationEvent(UUID.fromString("47b57a2c-5a60-42aa-b60c-bb9c55d66db1"),"reservation.created",version,Instant.parse("2026-11-04T00:00:00Z"),UUID.randomUUID(),"reservations",new IntegrationEvent.Payload("1","1",0,new IntegrationEvent.ItineraryRef("1")));}
    @Test void compatibleRepresentationDoesNotChangeSemanticIdentity(){
        var v1=event(1);var v2=event(2);
        assertThat(codec.decode(codec.encode(v2).getBytes()).semanticKey()).isEqualTo(v1.semanticKey());
        var altered=new IntegrationEvent(v1.messageId(),v1.type(),1,v1.occurredAt(),v1.correlationId(),v1.source(),new IntegrationEvent.Payload("2","1",0,new IntegrationEvent.ItineraryRef("1")));
        assertThat(altered.semanticKey()).isNotEqualTo(v1.semanticKey());
    }
    @Test void untrustedBodiesNeverReachDeadLetterVerbatim(){
        byte[] bad="{\"email\":\"secret@example.test\",\"document\":\"12345678\"}".getBytes();
        assertThatThrownBy(()->codec.decode(bad)).isInstanceOf(IllegalArgumentException.class);
        assertThat(codec.tombstone(bad)).doesNotContain("secret","12345678","email").contains("sha256");
        assertThatThrownBy(()->codec.decode(new byte[16385])).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void unknownSchemaRejectedAndValidContractRoundTrips(){
        var e=event(1);assertThat(codec.decode(codec.encode(e).getBytes())).isEqualTo(e);
        assertThatThrownBy(()->event(3)).isInstanceOf(IllegalArgumentException.class);
    }
}
