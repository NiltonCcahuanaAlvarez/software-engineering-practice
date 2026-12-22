package com.example.reservations.infrastructure.config;
import com.example.reservations.application.port.out.*;
import com.example.reservations.application.messaging.*;
import com.example.reservations.infrastructure.adapter.out.messaging.*;
import com.example.reservations.infrastructure.adapter.in.messaging.RabbitNotificationConsumer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.*;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.core.env.*;
import org.springframework.scheduling.annotation.EnableScheduling;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import java.time.Clock;
@Configuration(proxyBeanMethods=false) @EnableScheduling @EnableConfigurationProperties(MessagingProperties.class)
@Import(com.example.reservations.infrastructure.resilience.ResilienceConfiguration.class)
public class MessagingConfiguration {
    @Bean EventCodec eventCodec(ObjectMapper json){return new JsonEventCodec(json);}
    @Bean RetryPolicy messageRetry(){return new RetryPolicy(Math::random);}
    @Bean NotificationConsumerService notificationConsumerService(NotificationInbox inbox,EventCodec codec,Clock clock,LogContext logContext,ObjectProvider<io.micrometer.core.instrument.MeterRegistry> registries){
        return new NotificationConsumerService(observed(inbox,registries),codec,clock,logContext);
    }
    @Bean NotificationWorker notificationWorker(NotificationInbox inbox,NotificationEffect effect,EventCodec codec,Clock clock,RetryPolicy retry,LogContext logContext,ObjectProvider<io.micrometer.core.instrument.MeterRegistry> registries){
        return new NotificationWorker(observed(inbox,registries),effect,codec,clock,retry,logContext);
    }
    /** Cuenta lo consumido y mide el lag de extremo a extremo sin que application conozca Micrometer (docs/19 §4.3). */
    private static NotificationInbox observed(NotificationInbox inbox,ObjectProvider<io.micrometer.core.instrument.MeterRegistry> registries){
        return new com.example.reservations.infrastructure.observability.ObservedNotificationInbox(inbox,registries.getIfAvailable(io.micrometer.core.instrument.simple.SimpleMeterRegistry::new));
    }
    @Bean @ConditionalOnProperty(name="reservations.messaging.enabled",havingValue="true")
    RabbitEventPublisher rabbitPublisher(MessagingProperties settings,EventCodec codec,Environment env,ObjectProvider<io.micrometer.core.instrument.MeterRegistry> registries){
        if(env.acceptsProfiles(Profiles.of("prod"))&&(!settings.ssl()||settings.consumerEnabled()))
            throw new IllegalArgumentException("Production requires broker TLS; reference local consumer is not a production delivery provider");
        var metrics=registries.getIfAvailable(io.micrometer.core.instrument.simple.SimpleMeterRegistry::new);
        var log=new com.example.reservations.infrastructure.resilience.ThrottledLog(org.slf4j.LoggerFactory.getLogger("messaging.publisher"),java.time.Duration.ofMinutes(1));
        return new RabbitEventPublisher(settings,codec,(key,messageId) -> {
            metrics.counter("reservations.messaging.unroutable").increment();
            // Corre dentro de la correlación del mensaje (la abre el despachador); además lleva su messageId (auditoría O-09).
            log.log(org.slf4j.event.Level.WARN,"unroutable:"+key,"messaging.unroutable","Evento sin cola enlazada; pasa a la DLQ sin gastar reintentos","routingKey",key,"messageId",String.valueOf(messageId));
        });
    }
    /** Con broker: publicador protegido por circuito. Sin broker: cada intento falla como transitorio y el outbox conserva todo. */
    @Bean OutboxDispatcherService outboxDispatcher(DispatchStore store,ObjectProvider<RabbitEventPublisher> broker,
            @Qualifier("brokerCircuitBreaker") CircuitBreaker breaker,Clock clock,RetryPolicy retry,LogContext logContext,
            ObjectProvider<io.micrometer.core.instrument.MeterRegistry> registries){
        RabbitEventPublisher rabbit=broker.getIfAvailable();
        EventPublicationPort publisher=rabbit!=null?new CircuitBreakingEventPublisher(rabbit,breaker)
                :(payload,dead)->{throw new DeliveryFailure(DeliveryFailure.Kind.TRANSIENT);};
        var observed=new com.example.reservations.infrastructure.observability.ObservedDispatchStore(store,
                registries.getIfAvailable(io.micrometer.core.instrument.simple.SimpleMeterRegistry::new));
        return new OutboxDispatcherService(observed,publisher,clock,retry,logContext);
    }
    @Bean @ConditionalOnProperty(name={"reservations.messaging.enabled","reservations.messaging.consumer-enabled"},havingValue="true")
    RabbitNotificationConsumer rabbitConsumer(RabbitEventPublisher broker,NotificationConsumerService service,Clock clock,ObjectProvider<io.micrometer.core.instrument.MeterRegistry> registries,LogContext logContext){
        var metrics=registries.getIfAvailable(io.micrometer.core.instrument.simple.SimpleMeterRegistry::new);
        var log=new com.example.reservations.infrastructure.resilience.ThrottledLog(org.slf4j.LoggerFactory.getLogger("messaging.consumer"),java.time.Duration.ofMinutes(1));
        return new RabbitNotificationConsumer(broker,service,clock,error -> {
            String type=error.getClass().getSimpleName();
            metrics.counter("reservations.messaging.consumer.failures","category",com.example.reservations.infrastructure.resilience.ErrorCategory.of(error).label()).increment();
            // Sólo el tipo: el mensaje de la excepción puede traer datos del mensaje o de la conexión.
            log.log(org.slf4j.event.Level.WARN,"consumer:"+type,"task.failed","El consumidor de notificaciones falló y reintentará con espera","task","inbox-consume","errorClass",type);
        },Math::random,(event,cause) -> {
            metrics.counter("reservations.messaging.consumer.poisoned").increment();
            // Auditoría O-09: el registro nombra el mensaje (messageId, tipo) y lleva SU correlación, no la del ciclo del consumidor.
            try (var ignored = logContext.with(event == null ? null : event.correlationId())) {
                log.log(org.slf4j.event.Level.WARN,"poisoned:"+(event == null ? "?" : event.messageId()),"messaging.poisoned","Un mensaje falló 5 veces seguidas por una causa ajena a la infraestructura y se apartó a la DLQ",
                        "messageId",event == null ? "desconocido" : event.messageId().toString(),"messageType",event == null ? "desconocido" : event.type(),"errorClass",cause.getClass().getSimpleName());
            }
        });
    }
}
