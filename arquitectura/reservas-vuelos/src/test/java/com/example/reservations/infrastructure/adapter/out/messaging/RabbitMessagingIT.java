package com.example.reservations.infrastructure.adapter.out.messaging;
import com.example.reservations.application.messaging.*;
import com.example.reservations.application.port.out.*;
import com.example.reservations.infrastructure.config.MessagingProperties;
import com.example.reservations.infrastructure.adapter.in.messaging.RabbitNotificationConsumer;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.rabbitmq.client.*;
import org.junit.jupiter.api.*;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import java.time.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.mockito.ArgumentMatchers.argThat;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RabbitMessagingIT {
    GenericContainer<?> container;RabbitEventPublisher publisher;MessagingProperties settings;
    final JsonEventCodec codec=new JsonEventCodec(JsonMapper.builder().findAndAddModules().build());
    String vhost="test_messaging_"+UUID.randomUUID().toString().replace("-","");
    String user,password;int management;boolean vhostCreated;
    final HttpClient http=HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(3)).build();
    @BeforeAll void start() throws Exception {
        int port;
        if(System.getenv("TEST_BROKER_PORT")!=null){
            port=Integer.parseInt(System.getenv("TEST_BROKER_PORT"));management=Integer.parseInt(System.getenv("TEST_BROKER_MANAGEMENT_PORT"));
            user=System.getenv("TEST_BROKER_USER");password=System.getenv("TEST_BROKER_PASSWORD");
        }else{
            user="integration_test";password=UUID.randomUUID().toString();
            container=new GenericContainer<>(DockerImageName.parse("rabbitmq:4.2-management")).withEnv("RABBITMQ_DEFAULT_USER",user).withEnv("RABBITMQ_DEFAULT_PASS",password).withExposedPorts(5672,15672)
                    .waitingFor(org.testcontainers.containers.wait.strategy.Wait.forHttp("/api/overview").forPort(15672).withBasicCredentials(user,password));
            container.start();port=container.getMappedPort(5672);management=container.getMappedPort(15672);
        }
        admin("PUT","/vhosts/"+vhost,"{}");vhostCreated=true;admin("PUT","/permissions/"+vhost+"/"+user,"{\"configure\":\".*\",\"write\":\".*\",\"read\":\".*\"}");
        settings=new MessagingProperties(true,true,"localhost",port,vhost,user,password,false,3000,5000);
        publisher=new RabbitEventPublisher(settings,codec);
        try(var connection=publisher.newConnection();var channel=connection.createChannel()){RabbitEventPublisher.topology(channel);}
    }
    void admin(String method,String path,String body) throws Exception {
        var req=HttpRequest.newBuilder(URI.create("http://localhost:"+management+"/api"+path)).timeout(Duration.ofSeconds(5))
                .header("Authorization","Basic "+Base64.getEncoder().encodeToString((user+":"+password).getBytes(StandardCharsets.UTF_8)))
                .header("Content-Type","application/json").method(method,HttpRequest.BodyPublishers.ofString(body)).build();
        var response=http.send(req,HttpResponse.BodyHandlers.discarding());assertThat(response.statusCode()).isBetween(200,299);
    }
    @BeforeEach void clear() throws Exception {
        assertThat(vhost).startsWith("test_messaging_");
        try(var connection=publisher.newConnection();var channel=connection.createChannel()){channel.queuePurge(RabbitEventPublisher.QUEUE);channel.queuePurge(RabbitEventPublisher.DLQ);}
    }
    IntegrationEvent event(){return new IntegrationEvent(UUID.randomUUID(),"reservation.created",1,Instant.now(),UUID.randomUUID(),"reservations",new IntegrationEvent.Payload("1","1",0,new IntegrationEvent.ItineraryRef("1")));}
    @Test void consumerCanBeOfflineAndMessagesRemainDurable() throws Exception {
        var e=event();publisher.publish(codec.encode(e),false);publisher.close();
        try(var connection=publisher.newConnection();var channel=connection.createChannel()){
            var queued=channel.basicGet(RabbitEventPublisher.QUEUE,false);assertThat(queued).isNotNull();assertThat(codec.decode(queued.getBody())).isEqualTo(e);
            channel.basicAck(queued.getEnvelope().getDeliveryTag(),false);
        }
    }
    @Test void deadLetterIsRealAndPersistent() throws Exception {
        var e=event();publisher.publish(codec.encode(e),true);assertThat(publisher.dlqSize()).isEqualTo(1);
        try(var connection=publisher.newConnection();var channel=connection.createChannel()){
            var queued=channel.basicGet(RabbitEventPublisher.DLQ,true);assertThat(codec.decode(queued.getBody()).messageId()).isEqualTo(e.messageId());
            assertThat(queued.getProps().getDeliveryMode()).isEqualTo(2);
        }
    }
    @Test void transientInboxFailurePausesWithoutHotRequeueThenAcknowledges() throws Exception {
        // NotificationConsumerService es final y el MockMaker de pruebas es subclass: se usa el servicio real
        // sobre un inbox simulado que falla una vez, lo que reproduce una indisponibilidad transitoria de la base.
        var inbox=mock(NotificationInbox.class);doThrow(new IllegalStateException("DB_UNAVAILABLE")).doNothing().when(inbox).accept(any(),any());
        AtomicReference<Instant> time=new AtomicReference<>(Instant.now());Clock clock=new Clock(){public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return this;}public Instant instant(){return time.get();}};
        var service=new NotificationConsumerService(inbox,codec,clock);
        publisher.publish(codec.encode(event()),false);
        try(var consumer=new RabbitNotificationConsumer(publisher,service,clock)){
            consumer.poll(50);consumer.poll(50);verify(inbox,times(1)).accept(any(),any());
            time.set(time.get().plusSeconds(3));consumer.poll(50);verify(inbox,times(2)).accept(any(),any());
        }
        try(var connection=publisher.newConnection();var channel=connection.createChannel()){assertThat(channel.basicGet(RabbitEventPublisher.QUEUE,true)).isNull();}
    }
    /** docs/19 §1.4: la correlación de la petición que originó el mensaje cruza el broker real y llega al registro del consumidor. */
    @Test void theCorrelationOfTheOriginatingRequestCrossesTheBrokerAndIsOpenWhileTheInboxDecides() throws Exception {
        var correlation=UUID.randomUUID();
        var e=new IntegrationEvent(UUID.randomUUID(),"reservation.created",1,Instant.now(),correlation,"reservations",new IntegrationEvent.Payload("1","1",0,new IntegrationEvent.ItineraryRef("1")));
        var store=mock(DispatchStore.class);
        when(store.claim(any(),any())).thenReturn(Optional.of(new DispatchStore.Claim(e.messageId(),"EVENT",codec.encode(e),UUID.randomUUID(),1,correlation,e.type())),Optional.empty());
        var context=new com.example.reservations.infrastructure.logging.MdcLogContext();
        // Auditoría O-06: quien registra el resultado es el almacén del inbox, y lo hace dentro de la correlación del mensaje.
        var seenByTheInbox=new AtomicReference<String>();
        new OutboxDispatcherService(store,(payload,dead)->publisher.publish(payload,dead),Clock.systemUTC(),new RetryPolicy(()->0.5),context).dispatch(5);
        var inbox=mock(NotificationInbox.class);
        doAnswer(call->{seenByTheInbox.set(org.slf4j.MDC.get("correlationId"));return null;}).when(inbox).accept(any(),any());
        var service=new NotificationConsumerService(inbox,codec,Clock.systemUTC(),context);
        try(var consumer=new RabbitNotificationConsumer(publisher,service,Clock.systemUTC())){consumer.poll(5);}
        verify(inbox).accept(any(),any());
        assertThat(seenByTheInbox.get()).as("la correlación de la petición, tras cruzar el broker").isEqualTo(correlation.toString());
        assertThat(org.slf4j.MDC.get("correlationId")).as("y no queda abierta al terminar").isNull();
    }
    @Test void malformedPersonalDataIsSanitizedBeforeDeadLetterPublication() throws Exception {
        publisher.publish("{\"email\":\"private@example.test\"}",true);
        try(var connection=publisher.newConnection();var channel=connection.createChannel()){
            var queued=channel.basicGet(RabbitEventPublisher.DLQ,true);
            assertThat(new String(queued.getBody(),StandardCharsets.UTF_8)).doesNotContain("private", "email").contains("sha256");
        }
    }

    @Test void exhaustedAttemptsAreRoutedToRealDlqByDispatcher() throws Exception {
        var e=event();var store=mock(DispatchStore.class);
        var last=new DispatchStore.Claim(e.messageId(),"EVENT",codec.encode(e),UUID.randomUUID(),5);
        var dead=new DispatchStore.Claim(e.messageId(),"DEAD",codec.encode(e),UUID.randomUUID(),1);
        when(store.claim(any(),any())).thenReturn(Optional.of(last),Optional.of(dead),Optional.empty());
        EventPublicationPort target=(payload,isDead)->{if(!isDead)throw new DeliveryFailure(DeliveryFailure.Kind.TRANSIENT);publisher.publish(payload,true);};
        new OutboxDispatcherService(store,target,Clock.systemUTC(),new RetryPolicy(()->0.5)).dispatch(50);
        verify(store).failed(eq(last),any(),eq(true));verify(store).published(eq(dead),any());
        assertThat(publisher.dlqSize()).isEqualTo(1);
        try(var connection=publisher.newConnection();var channel=connection.createChannel()){
            assertThat(codec.decode(channel.basicGet(RabbitEventPublisher.DLQ,true).getBody()).messageId()).isEqualTo(e.messageId());
        }
    }
    @Test void unroutablePublishIsPermanentAndTheTopologyHealsForTheNextMessages() throws Exception {
        publisher.publish(codec.encode(event()),false); // Establish publisher connection and topology.
        try(var connection=publisher.newConnection();var channel=connection.createChannel()){
            channel.queueUnbind(RabbitEventPublisher.QUEUE,RabbitEventPublisher.EXCHANGE,"reservation.created.v1");
            // H8: ninguna cola recibe la clave. No es un broker enfermo: es PERMANENTE (a la DLQ sin gastar reintentos).
            assertThatThrownBy(()->publisher.publish(codec.encode(event()),false)).isInstanceOfSatisfying(DeliveryFailure.class,
                    f->assertThat(f.kind()).isEqualTo(DeliveryFailure.Kind.PERMANENT));
            // La topología se redeclaró: el siguiente evento del mismo tipo se entrega sin reconectar a mano ni reiniciar.
            publisher.publish(codec.encode(event()),false);
            assertThat(channel.queueDeclarePassive(RabbitEventPublisher.QUEUE).getMessageCount()).as("1.º y 3.º; el no enrutable no se entrega").isEqualTo(2);
        }
    }
    @Test void anEventWithoutAnyBoundQueueNeverOpensTheBrokerCircuitNorWastesAttempts() throws Exception {
        var keys=new java.util.ArrayList<String>();var unroutableIds=new java.util.ArrayList<String>();
        var observed=new RabbitEventPublisher(settings,codec,(String key,String messageId)->{keys.add(key);unroutableIds.add(messageId);});
        var breaker=com.example.reservations.infrastructure.resilience.FailurePolicies.breaker("broker",
                new com.example.reservations.infrastructure.resilience.BreakerSettings(false,10,5,60f,Duration.ofSeconds(2),60f,Duration.ofSeconds(30),2),
                com.example.reservations.infrastructure.resilience.FailurePolicies::brokerFailure);
        var protectedPublisher=new com.example.reservations.infrastructure.adapter.out.messaging.CircuitBreakingEventPublisher(observed,breaker);
        // Versión de esquema 2: el sistema aún no la emite y la topología sólo enlaza .v1 (hoy sería "no enrutable").
        var v2=new IntegrationEvent(UUID.randomUUID(),"reservation.created",2,Instant.now(),UUID.randomUUID(),"reservations",new IntegrationEvent.Payload("1","1",0,new IntegrationEvent.ItineraryRef("1")));
        for(int i=0;i<10;i++)assertThatThrownBy(()->protectedPublisher.publish(codec.encode(v2),false)).isInstanceOfSatisfying(DeliveryFailure.class,
                f->assertThat(f.kind()).isEqualTo(DeliveryFailure.Kind.PERMANENT));
        assertThat(breaker.getState()).as("10 mensajes sin cola no son un broker enfermo").isEqualTo(io.github.resilience4j.circuitbreaker.CircuitBreaker.State.CLOSED);
        assertThat(keys).hasSize(10).containsOnly("reservation.created.v2"); // sólo la clave de enrutamiento, nunca datos de la reserva
        assertThat(unroutableIds).as("auditoría O-09: el hook dice QUÉ mensaje no tenía cola").hasSize(10).allSatisfy(id->assertThat(id).isEqualTo(v2.messageId().toString()));
        protectedPublisher.publish(codec.encode(event()),false);            // los sanos siguen fluyendo por la misma conexión
        // El despachador lo aparta al instante: terminal=true, sin consumir los 5 intentos.
        var store=mock(DispatchStore.class);
        var claim=new DispatchStore.Claim(v2.messageId(),"EVENT",codec.encode(v2),UUID.randomUUID(),1);
        when(store.claim(any(),any())).thenReturn(Optional.of(claim),Optional.empty());
        new OutboxDispatcherService(store,observed,Clock.systemUTC(),new RetryPolicy(()->0.5)).dispatch(5);
        verify(store).failed(eq(claim),any(),eq(true));
        observed.close();
    }

    /** Inbox simulado: el evento "venenoso" falla con la excepción que se indique; el resto se acepta. */
    private NotificationInbox inboxFailingFor(IntegrationEvent bad,java.util.function.Supplier<RuntimeException> failure) {
        var inbox=mock(NotificationInbox.class);
        doAnswer(call->{ if(((IntegrationEvent)call.getArgument(0)).messageId().equals(bad.messageId())) { var f=failure.get(); if(f!=null)throw f; } return null; })
                .when(inbox).accept(any(),any());
        return inbox;
    }
    private Clock steppingClock(AtomicReference<Instant> time){return new Clock(){public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return this;}public Instant instant(){return time.get();}};
    }
    @Test void aMessageThatAlwaysFailsOutsideInfrastructureIsIsolatedToTheDlqAndTheQueueKeepsMoving() throws Exception {
        var bad=event();var good=event();
        var inbox=inboxFailingFor(bad,()->new IllegalStateException("fallo determinista"));
        AtomicReference<Instant> time=new AtomicReference<>(Instant.now());var clock=steppingClock(time);
        var poisoned=new java.util.ArrayList<Exception>();var poisonedEvents=new java.util.ArrayList<IntegrationEvent>();
        publisher.publish(codec.encode(bad),false);publisher.publish(codec.encode(good),false);
        try(var consumer=new RabbitNotificationConsumer(publisher,new NotificationConsumerService(inbox,codec,clock),clock,e->{},()->0.5,(IntegrationEvent event,Exception cause)->{poisoned.add(cause);poisonedEvents.add(event);})){
            for(int cycle=0;cycle<12;cycle++){consumer.poll(50);time.set(time.get().plusSeconds(61));}
        }
        assertThat(poisoned).as("apartado una sola vez").hasSize(1);
        assertThat(poisonedEvents).as("auditoría O-09: el hook identifica el mensaje apartado (messageId y correlación)").hasSize(1);
        assertThat(poisonedEvents.getFirst().messageId()).isEqualTo(bad.messageId());
        assertThat(poisonedEvents.getFirst().correlationId()).isEqualTo(bad.correlationId());
        assertThat(publisher.dlqSize()).isEqualTo(1);
        verify(inbox,times(1)).accept(argThat(e->e.messageId().equals(good.messageId())),any());   // el siguiente avanzó
        verify(inbox,times(5)).accept(argThat(e->e.messageId().equals(bad.messageId())),any());    // exactamente 5 intentos
        try(var connection=publisher.newConnection();var channel=connection.createChannel()){
            assertThat(channel.queueDeclarePassive(RabbitEventPublisher.QUEUE).getMessageCount()).as("la cola quedó vacía").isZero();
            assertThat(codec.decode(channel.basicGet(RabbitEventPublisher.DLQ,true).getBody()).messageId()).isEqualTo(bad.messageId());
        }
    }
    @Test void aDatabaseOutageNeverIsolatesAMessageNoMatterHowLongItLasts() throws Exception {
        var held=event();var outage=new java.util.concurrent.atomic.AtomicBoolean(true);
        var inbox=inboxFailingFor(held,()->outage.get()?new org.springframework.dao.QueryTimeoutException("base de datos no disponible"):null);
        AtomicReference<Instant> time=new AtomicReference<>(Instant.now());var clock=steppingClock(time);
        var poisoned=new java.util.ArrayList<Exception>();
        publisher.publish(codec.encode(held),false);
        try(var consumer=new RabbitNotificationConsumer(publisher,new NotificationConsumerService(inbox,codec,clock),clock,e->{},()->0.5,(Exception cause)->poisoned.add(cause))){
            for(int cycle=0;cycle<20;cycle++){consumer.poll(50);time.set(time.get().plusSeconds(61));}   // 20 ciclos fallidos, el cuádruple del umbral
            assertThat(poisoned).as("una caída de la base no es un mensaje venenoso").isEmpty();
            assertThat(publisher.dlqSize()).isZero();
            outage.set(false);                                                                         // la base vuelve
            consumer.poll(50);
        }
        verify(inbox,times(21)).accept(any(),any());   // 20 intentos fallidos y el que por fin se aceptó
        try(var connection=publisher.newConnection();var channel=connection.createChannel()){
            assertThat(channel.queueDeclarePassive(RabbitEventPublisher.QUEUE).getMessageCount()).as("el mensaje esperó y se procesó").isZero();
        }
    }
    @AfterAll void stop() throws Exception {if(publisher!=null)publisher.close();if(vhostCreated && vhost.startsWith("test_messaging_"))admin("DELETE","/vhosts/"+vhost,"");if(container!=null)container.stop();}
}
