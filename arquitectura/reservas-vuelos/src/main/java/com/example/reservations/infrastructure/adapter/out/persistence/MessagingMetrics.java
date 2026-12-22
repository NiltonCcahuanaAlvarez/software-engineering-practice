package com.example.reservations.infrastructure.adapter.out.persistence;
import io.micrometer.core.instrument.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import com.example.reservations.infrastructure.adapter.out.messaging.RabbitEventPublisher;
import java.util.concurrent.atomic.AtomicLong;
@Component
public final class MessagingMetrics {
    private final JdbcTemplate db;private final ObjectProvider<RabbitEventPublisher> broker;private final MeterRegistry meters;
    private final com.example.reservations.infrastructure.resilience.ThrottledLog log=new com.example.reservations.infrastructure.resilience.ThrottledLog(org.slf4j.LoggerFactory.getLogger("messaging.metrics"),java.time.Duration.ofMinutes(1));
    private final AtomicLong pending=new AtomicLong(),oldest=new AtomicLong(),published=new AtomicLong(),failed=new AtomicLong(),dlq=new AtomicLong(-1),sampled=new AtomicLong();
    public MessagingMetrics(JdbcTemplate db,MeterRegistry meters,ObjectProvider<RabbitEventPublisher> broker) {
        this.db=db;this.broker=broker;this.meters=meters;
        gauge(meters,"pending",pending);gauge(meters,"oldest.seconds",oldest);gauge(meters,"dispatched",published);
        gauge(meters,"failed",failed);gauge(meters,"dlq.size",dlq);gauge(meters,"sample.epoch",sampled);
    }
    private void gauge(MeterRegistry m,String name,AtomicLong value){Gauge.builder("reservations.messaging."+name,value,AtomicLong::get).register(m);}
    @Scheduled(initialDelay=5000,fixedDelay=10000) public void refresh() {
        try (var cycle = com.example.reservations.infrastructure.logging.Correlation.cycle()) { sample(); }
    }
    private void sample() {
        try {
            pending.set(db.queryForObject("SELECT count(*) FROM outbox_message WHERE state IN ('PENDING','IN_FLIGHT')",Long.class));
            oldest.set(db.queryForObject("SELECT coalesce(greatest(0,extract(epoch FROM now()-min(occurred_at)))::bigint,0) FROM outbox_message WHERE state IN ('PENDING','IN_FLIGHT')",Long.class));
            published.set(db.queryForObject("SELECT count(*) FROM outbox_message WHERE state='PUBLISHED' AND destination='EVENT'",Long.class));
            failed.set(db.queryForObject("SELECT count(*) FROM outbox_message WHERE destination='DEAD' OR state='LEGACY_REVIEW'",Long.class));
            var b=broker.getIfAvailable();dlq.set(b==null?-1:b.dlqSize());sampled.set(java.time.Instant.now().getEpochSecond());
        }catch(RuntimeException error){
            // Auditoría O-07b: antes se tragaba sin un log y dejaba pending/oldest con el último valor bueno, así que OutboxAtrasado miraba un
            // número congelado. Ahora todo vuelve a -1 (valor reconocible), sample.epoch a 0 y el fallo se cuenta y se registra.
            pending.set(-1);oldest.set(-1);published.set(-1);failed.set(-1);dlq.set(-1);sampled.set(0);
            var category=com.example.reservations.infrastructure.resilience.ErrorCategory.of(error);
            meters.counter("reservations.messaging.tick.failures","stage","metrics","category",category.label()).increment();
            log.log(org.slf4j.event.Level.WARN,"metrics:"+category,"task.failed","No se pudo muestrear el estado del outbox","task","metrics-refresh","category",category.label(),"errorClass",error.getClass().getSimpleName());
        }
    }
}
