package com.example.reservations.infrastructure.adapter.out.messaging;
import com.example.reservations.application.port.out.*;
import com.example.reservations.application.messaging.*;
import com.example.reservations.infrastructure.config.MessagingProperties;
import com.rabbitmq.client.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
/** Lazy connection; no startup dependency and no automatic retries of an individual publish. */
public final class RabbitEventPublisher implements EventPublicationPort,AutoCloseable {
    public static final String EXCHANGE="reservations.events.v1",QUEUE="notifications.reservations.v1",DEAD_EXCHANGE="notifications.dead.v1",DLQ=QUEUE+".dlq";
    public static final String DEAD_KEY="notifications.reservations.failed.v1";
    private final MessagingProperties settings; private final EventCodec codec;
    private Connection connection; private Channel channel; private final AtomicBoolean returned=new AtomicBoolean();
    private final java.util.function.BiConsumer<String,String> onUnroutable;
    public RabbitEventPublisher(MessagingProperties settings,EventCodec codec){this(settings,codec,(key,id) -> {});}
    /** {@code onUnroutable} recibe la clave de enrutamiento (tipo + versión de esquema; nunca datos de la reserva) de cada evento sin cola. */
    public RabbitEventPublisher(MessagingProperties settings,EventCodec codec,java.util.function.Consumer<String> onUnroutable){this(settings,codec,(key,id) -> onUnroutable.accept(key));}
    /** Igual, y además el {@code messageId} del evento (auditoría O-09: antes se sabía que ALGO no tenía cola, no qué mensaje). */
    public RabbitEventPublisher(MessagingProperties settings,EventCodec codec,java.util.function.BiConsumer<String,String> onUnroutable){this.settings=settings;this.codec=codec;this.onUnroutable=onUnroutable;}
    /** El evento de un cuerpo recibido, si se puede decodificar: sirve para identificar un mensaje sin escribir su contenido. */
    public java.util.Optional<com.example.reservations.application.messaging.IntegrationEvent> identify(byte[] body){
        try{return java.util.Optional.of(codec.decode(body));}catch(RuntimeException notDecodable){return java.util.Optional.empty();}
    }
    public Connection newConnection() throws Exception {
        ConnectionFactory f=new ConnectionFactory();f.setHost(settings.host());f.setPort(settings.port());f.setVirtualHost(settings.vhost());
        f.setUsername(settings.username());f.setPassword(settings.password());f.setConnectionTimeout(settings.connectionTimeoutMs());
        f.setHandshakeTimeout(settings.connectionTimeoutMs());f.setChannelRpcTimeout(settings.confirmTimeoutMs());f.setRequestedHeartbeat(15);
        f.setAutomaticRecoveryEnabled(false);f.setTopologyRecoveryEnabled(false);f.setMaxInboundMessageBodySize(65536);
        if(settings.ssl()){f.useSslProtocol();f.enableHostnameVerification();}
        return f.newConnection("reservations-messaging");
    }
    public static void topology(Channel c) throws Exception {
        c.exchangeDeclare(EXCHANGE,"topic",true);c.exchangeDeclare(DEAD_EXCHANGE,"direct",true);
        Map<String,Object> args=new HashMap<>();args.put("x-queue-type","quorum");args.put("x-max-length-bytes",10485760);args.put("x-overflow","reject-publish");
        // Durable inbox handles retries; system outages must not burn broker delivery limits.
        args.put("x-delivery-limit",-1);
        c.queueDeclare(QUEUE,true,false,false,args);c.queueDeclare(DLQ,true,false,false,args);
        for(String type:List.of("created","modified","cancelled","confirmed"))c.queueBind(QUEUE,EXCHANGE,"reservation."+type+".v1");
        c.queueBind(DLQ,DEAD_EXCHANGE,DEAD_KEY);
    }
    private void connect() throws Exception {
        if(channel!=null&&channel.isOpen())return;
        close();connection=newConnection();channel=connection.createChannel();topology(channel);channel.confirmSelect();
        channel.addReturnListener((ReturnCallback)r -> returned.set(true));
    }
    @Override public synchronized void publish(String data,boolean dead) {
        byte[] body=data.getBytes(StandardCharsets.UTF_8);
        String key=DEAD_KEY,id=null;
        if(!dead) {
            try {var e=codec.decode(body);key=e.type()+".v"+e.schemaVersion();id=e.messageId().toString();}
            catch(IllegalArgumentException ex){throw new DeliveryFailure(DeliveryFailure.Kind.PERMANENT);}
        }
        else {
            try { id=codec.decode(body).messageId().toString(); }
            catch(IllegalArgumentException e) { data=codec.tombstone(body);body=data.getBytes(StandardCharsets.UTF_8); }
        }
        boolean unroutable;
        try {
            connect();returned.set(false);
            var properties=new AMQP.BasicProperties.Builder().deliveryMode(2).contentType("application/json").messageId(id).build();
            channel.basicPublish(dead?DEAD_EXCHANGE:EXCHANGE,key,true,properties,body);
            channel.waitForConfirmsOrDie(settings.confirmTimeoutMs());
            unroutable=returned.get();
        } catch(Exception error) { close(); throw new DeliveryFailure(DeliveryFailure.Kind.TRANSIENT); }
        if(unroutable) {
            // Auditoría H8: que ninguna cola reciba la clave NO es un broker enfermo. Es el mensaje (versión de esquema sin
            // enlace) o una deriva de topología. Por eso es PERMANENTE (el outbox lo aparta a la DLQ sin gastar los 5
            // intentos), no cuenta contra el circuito y NO se cierra la conexión, que está sana. Se redeclara la topología
            // para que los mensajes siguientes recuperen un enlace borrado.
            try{topology(channel);}catch(Exception healFailure){close();}
            try{onUnroutable.accept(key,id);}catch(RuntimeException ignored){/* el observador nunca debe romper la publicación */}
            throw new DeliveryFailure(DeliveryFailure.Kind.PERMANENT);
        }
    }
    public synchronized long dlqSize() {
        try {connect();return channel.queueDeclarePassive(DLQ).getMessageCount();}
        catch(Exception e){close();return -1;}
    }
    @Override public synchronized void close() {
        if(connection!=null)try{connection.abort();}catch(Exception ignored){}
        channel=null;connection=null;
    }
}
