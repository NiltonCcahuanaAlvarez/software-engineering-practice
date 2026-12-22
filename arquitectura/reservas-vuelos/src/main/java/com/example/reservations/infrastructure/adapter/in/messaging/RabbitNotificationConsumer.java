package com.example.reservations.infrastructure.adapter.in.messaging;
import com.example.reservations.application.messaging.NotificationConsumerService;
import com.example.reservations.infrastructure.adapter.out.messaging.RabbitEventPublisher;
import com.rabbitmq.client.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.Arrays;
/**
 * Holds an unacked delivery across inbox outages instead of hot requeueing.
 *
 * <p>Auditoría H9: un mensaje que falla SIEMPRE por una causa que no es de infraestructura (p. ej. una excepción
 * determinista al procesarlo) bloqueaba la cola para siempre, sin ceiling ni señal. Ahora, tras
 * {@link #POISON_ATTEMPTS} fallos seguidos del MISMO mensaje que no se deben a una caída de la base o del canal, se aparta
 * a la DLQ y se confirma, de modo que los siguientes avanzan. Una caída de la base nunca aparta nada: el mensaje espera.
 */
public final class RabbitNotificationConsumer implements AutoCloseable {
    /** Fallos seguidos del mismo mensaje, ajenos a la infraestructura, tras los que se considera venenoso. */
    static final int POISON_ATTEMPTS = 5;
    private final RabbitEventPublisher broker;private final NotificationConsumerService service;private final Clock clock;
    private Connection connection;private Channel channel;private GetResponse pending;private Instant resume=Instant.MIN;private int failures;
    private int messageFailures;private int failingBody;
    private final java.util.function.Consumer<Exception> onFailure;private final java.util.function.DoubleSupplier random;
    private final java.util.function.BiConsumer<com.example.reservations.application.messaging.IntegrationEvent,Exception> onPoison;
    public RabbitNotificationConsumer(RabbitEventPublisher broker,NotificationConsumerService service,Clock clock){this(broker,service,clock,ex -> {});}
    /** {@code onFailure} recibe cada fallo de un ciclo (antes se descartaban sin rastro); un fallo del propio observador se ignora. */
    public RabbitNotificationConsumer(RabbitEventPublisher broker,NotificationConsumerService service,Clock clock,java.util.function.Consumer<Exception> onFailure){this(broker,service,clock,onFailure,Math::random);}
    /** {@code random} aporta el jitter (±20 %) de la espera entre ciclos fallidos: varias instancias no reanudan sincronizadas. */
    public RabbitNotificationConsumer(RabbitEventPublisher broker,NotificationConsumerService service,Clock clock,java.util.function.Consumer<Exception> onFailure,java.util.function.DoubleSupplier random){this(broker,service,clock,onFailure,random,ex -> {});}
    /** {@code onPoison} se invoca una vez por cada mensaje apartado a la DLQ por venenoso. */
    public RabbitNotificationConsumer(RabbitEventPublisher broker,NotificationConsumerService service,Clock clock,java.util.function.Consumer<Exception> onFailure,java.util.function.DoubleSupplier random,java.util.function.Consumer<Exception> onPoison){this(broker,service,clock,onFailure,random,(event,cause) -> onPoison.accept(cause));}
    /** Igual, y además el evento del mensaje apartado (puede ser null si no se pudo decodificar): auditoría O-09. */
    public RabbitNotificationConsumer(RabbitEventPublisher broker,NotificationConsumerService service,Clock clock,java.util.function.Consumer<Exception> onFailure,java.util.function.DoubleSupplier random,java.util.function.BiConsumer<com.example.reservations.application.messaging.IntegrationEvent,Exception> onPoison){this.broker=broker;this.service=service;this.clock=clock;this.onFailure=onFailure;this.random=random;this.onPoison=onPoison;}
    public synchronized void poll(int batch) {
        if(clock.instant().isBefore(resume))return;
        try {
            if(channel==null||!channel.isOpen()) {close();connection=broker.newConnection();channel=connection.createChannel();RabbitEventPublisher.topology(channel);}
            for(int i=0;i<batch;i++) {
                if(pending==null)pending=channel.basicGet(RabbitEventPublisher.QUEUE,false);
                if(pending==null)return;
                service.receive(pending.getBody()); // ACK only after durable inbox or quarantine intent.
                channel.basicAck(pending.getEnvelope().getDeliveryTag(),false);pending=null;failures=0;messageFailures=0;
            }
        } catch(Exception ex) {
            failures=Math.min(failures+1,6);long baseMillis=Math.min(60,1L<<failures)*1000L;resume=clock.instant().plusMillis(Math.min(60_000L,(long)(baseMillis*(0.8+0.4*Math.max(0,Math.min(1,random.getAsDouble()))))));
            if(pending!=null&&!infrastructureFailure(ex))countFailureOfPending(ex);
            if(channel!=null&&!channel.isOpen())close();
            try{onFailure.accept(ex);}catch(RuntimeException ignored){/* el observador nunca debe romper el ciclo */}
        }
    }
    /** Cuenta el fallo contra ESTE mensaje (por su contenido: si cambia el mensaje, el contador empieza de nuevo). */
    private void countFailureOfPending(Exception cause) {
        int body=Arrays.hashCode(pending.getBody());
        if(body!=failingBody){failingBody=body;messageFailures=0;}
        if(++messageFailures<POISON_ATTEMPTS)return;
        try {
            // A la DLQ primero y confirmar después: si el broker falla, el mensaje sigue retenido y se reintenta el aislamiento.
            broker.publish(new String(pending.getBody(),StandardCharsets.UTF_8),true);
            channel.basicAck(pending.getEnvelope().getDeliveryTag(),false);
            var identified=broker.identify(pending.getBody()).orElse(null);
            pending=null;messageFailures=0;failures=0;resume=Instant.MIN;
            try{onPoison.accept(identified,cause);}catch(RuntimeException ignored){/* observador */}
        } catch(Exception cannotIsolate) { /* se reintentará en el próximo ciclo; el mensaje no se pierde */ }
    }
    /** Caída de la base de datos o del canal AMQP: es de la infraestructura, no del mensaje, y nunca lo aparta. */
    static boolean infrastructureFailure(Throwable error) {
        if(com.example.reservations.infrastructure.resilience.DataAccessFailures.isAvailability(error)) return true;
        for(Throwable t=error;t!=null;t=t.getCause()==t?null:t.getCause())
            if(t instanceof AlreadyClosedException||t instanceof ShutdownSignalException) return true;
        return false;
    }
    @Override public synchronized void close(){if(connection!=null)try{connection.abort();}catch(Exception ignored){}connection=null;channel=null;pending=null;}
}
