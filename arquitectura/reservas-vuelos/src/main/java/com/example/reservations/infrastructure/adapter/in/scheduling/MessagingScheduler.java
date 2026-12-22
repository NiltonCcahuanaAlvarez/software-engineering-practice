package com.example.reservations.infrastructure.adapter.in.scheduling;
import com.example.reservations.application.messaging.*;
import com.example.reservations.infrastructure.adapter.in.messaging.RabbitNotificationConsumer;
import com.example.reservations.infrastructure.logging.Correlation;
import com.example.reservations.infrastructure.resilience.ThrottledLog;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.slf4j.event.Level;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.Duration;
@Component @ConditionalOnProperty(name={"reservations.messaging.enabled","reservations.outbox.dispatch-enabled"},havingValue="true")
public final class MessagingScheduler {
    private final OutboxDispatcherService dispatcher;private final NotificationWorker worker;private final ObjectProvider<RabbitNotificationConsumer> consumer;
    private final MeterRegistry metrics;private final ThrottledLog log=new ThrottledLog(org.slf4j.LoggerFactory.getLogger("messaging.scheduler"),Duration.ofMinutes(1));
    public MessagingScheduler(OutboxDispatcherService dispatcher,NotificationWorker worker,ObjectProvider<RabbitNotificationConsumer> consumer,ObjectProvider<MeterRegistry> registries){
        this.dispatcher=dispatcher;this.worker=worker;this.consumer=consumer;this.metrics=registries.getIfAvailable(SimpleMeterRegistry::new);
    }
    /**
     * Tres tareas independientes (auditoría H12): antes eran una sola en un único hilo, y un broker lento (hasta 5 s de
     * confirmación por mensaje, 50 mensajes) retrasaba también la lectura del buzón y el procesamiento de las notificaciones.
     * Cada tarea tiene su propio retardo fijo, así que nunca se solapa consigo misma, pero ya no espera a las otras. Necesitan
     * {@value #TASKS} hilos: {@code spring.task.scheduling.pool.size} (comprobado por {@code ApplicationPropertiesTest}).
     * El ciclo siguiente reintenta (la fuente es durable); cada fallo deja contador y un aviso con límite de frecuencia.
     * Cada ciclo abre su propio {@code correlationId} (docs/19-observabilidad.md §1.4): ningún registro queda sin él.
     */
    public static final int TASKS = 3;
    @Scheduled(fixedDelayString="${reservations.outbox.dispatch-interval:5000}")
    public void dispatchTick(){
        run("dispatch","outbox-dispatch",() -> dispatcher.dispatch(50));
    }
    @Scheduled(fixedDelayString="${reservations.outbox.dispatch-interval:5000}")
    public void consumeTick(){
        consumer.ifAvailable(c -> run("consumer","inbox-consume",() -> c.poll(50)));
    }
    @Scheduled(fixedDelayString="${reservations.outbox.dispatch-interval:5000}")
    public void workTick(){
        consumer.ifAvailable(c -> run("worker","inbox-work",() -> worker.dispatch(50)));
    }
    private void run(String stage,String task,Runnable work){
        try (var ignored = Correlation.cycle()) {
            Timer.Sample sample = Timer.start(metrics);
            try{work.run();}catch(RuntimeException error){failed(stage,error);}
            finally{sample.stop(Timer.builder("reservations.scheduler.duration").tag("task",task)
                    .serviceLevelObjectives(Duration.ofMillis(50),Duration.ofMillis(250),Duration.ofSeconds(1),Duration.ofSeconds(5),Duration.ofSeconds(30))
                    .register(metrics));}
        }
    }
    private void failed(String stage,RuntimeException error){
        String type=error.getClass().getSimpleName();
        var category=com.example.reservations.infrastructure.resilience.ErrorCategory.of(error);
        // La etiqueta es una categoría CERRADA; la clase concreta va al log (auditoría O-15).
        metrics.counter("reservations.messaging.tick.failures","stage",stage,"category",category.label()).increment();
        log.log(Level.WARN,stage+":"+type,"task.failed","Falló una etapa del ciclo de mensajería","task",stage,"category",category.label(),"errorClass",type);
    }
}
