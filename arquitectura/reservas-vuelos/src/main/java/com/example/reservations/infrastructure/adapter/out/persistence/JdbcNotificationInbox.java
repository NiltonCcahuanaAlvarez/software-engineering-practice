package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.application.port.out.*;
import com.example.reservations.application.messaging.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.stereotype.Component;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
@Component
public final class JdbcNotificationInbox implements NotificationInbox {
    private final JdbcTemplate db; private final TransactionTemplate tx; private final EventCodec codec;
    private final io.micrometer.core.instrument.MeterRegistry meters;
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(JdbcNotificationInbox.class);
    public JdbcNotificationInbox(JdbcTemplate db,PlatformTransactionManager manager,EventCodec codec,org.springframework.beans.factory.ObjectProvider<io.micrometer.core.instrument.MeterRegistry> registries) {
        this.db=db;this.tx=new TransactionTemplate(manager);this.codec=codec;
        this.meters=registries.getIfAvailable(io.micrometer.core.instrument.simple.SimpleMeterRegistry::new);
    }
    /**
     * Resultado de recibir un mensaje. Es quien lo decide el que lo registra y lo cuenta (auditoría O-06): antes la cuarentena por edad,
     * conflicto de bandeja o de versión ocurría aquí dentro sin un solo log, el servicio escribía "Mensaje recibido" y la métrica
     * contaba "aceptado". Se escribe DESPUÉS de confirmar la transacción y dentro de la correlación del mensaje.
     */
    private enum Received { ACCEPTED, SUPERSEDED, DUPLICATE, QUARANTINED }
    @Override public void accept(IntegrationEvent e,Instant now) {
        var result=new java.util.concurrent.atomic.AtomicReference<Received>(Received.ACCEPTED);
        tx.executeWithoutResult(s -> {
            if(e.occurredAt().isBefore(now.minus(Duration.ofDays(30))) || e.occurredAt().isAfter(now.plusSeconds(60))) {
                quarantine(e.messageId(),codec.encode(e),"AGE_REVIEW",now);result.set(Received.QUARANTINED);return;
            }
            int inserted=db.update("INSERT INTO notification_inbox(id,semantic_key,received_at,reservation_id,reservation_version) VALUES (?,?,?,?,?) ON CONFLICT DO NOTHING",e.messageId(),e.semanticKey(),Timestamp.from(now),e.payload().reservationId(),e.payload().reservationVersion());
            if(inserted==0) {
                String key=db.queryForObject("SELECT semantic_key FROM notification_inbox WHERE id=?",String.class,e.messageId());
                if(!e.semanticKey().equals(key)){quarantine(e.messageId(),codec.encode(e),"INBOX_CONFLICT",now);result.set(Received.QUARANTINED);}
                else result.set(Received.DUPLICATE);
                return;
            }
            db.update("INSERT INTO notification_cursor(reservation_id,version) VALUES (?,-1) ON CONFLICT DO NOTHING",e.payload().reservationId());
            long version=db.queryForObject("SELECT version FROM notification_cursor WHERE reservation_id=? FOR UPDATE",Long.class,e.payload().reservationId());
            if(version==e.payload().reservationVersion()) { quarantine(e.messageId(),codec.encode(e),"VERSION_CONFLICT",now);result.set(Received.QUARANTINED);return; }
            String state=version>e.payload().reservationVersion()?"SUPERSEDED":"PENDING";
            result.set(state.equals("PENDING")?Received.ACCEPTED:Received.SUPERSEDED);
            if(state.equals("PENDING")) {
                db.update("UPDATE notification_cursor SET version=? WHERE reservation_id=?",e.payload().reservationVersion(),e.payload().reservationId());
                db.update("UPDATE notification_work SET state='SUPERSEDED' WHERE state='PENDING' AND id IN (SELECT id FROM notification_inbox WHERE reservation_id=? AND reservation_version<?)",e.payload().reservationId(),e.payload().reservationVersion());
            }
            db.update("INSERT INTO notification_work(id,payload,state,next_attempt_at) VALUES (?,?::jsonb,?,?)",e.messageId(),codec.encode(e),state,Timestamp.from(now));
        });
        observe(e,result.get());
    }
    private void observe(IntegrationEvent e,Received received) {
        String type=com.example.reservations.infrastructure.observability.ObservedDispatchStore.type(e.type());
        String outcome=received.name().toLowerCase(java.util.Locale.ROOT);
        meters.counter("reservations.messaging.consumed","type",type,"outcome",outcome).increment();
        // La cuarentena ya escribió su propio WARN con la razón (quarantine); un duplicado es lo normal con entrega al-menos-una-vez.
        if(received==Received.QUARANTINED)return;
        var event=received==Received.DUPLICATE?LOG.atDebug():LOG.atInfo();
        event.addKeyValue("event","messaging.consume").addKeyValue("messageId",e.messageId()).addKeyValue("messageType",e.type())
                .addKeyValue("outcome",outcome).log("Mensaje recibido");
    }
    @Override public void quarantine(UUID id,String safe,String reason,Instant now) {
        persistQuarantine(id,safe,reason,now);
        // Auditoría O-06: ningún camino de cuarentena es silencioso. La razón es un conjunto cerrado (AGE_REVIEW, INBOX_CONFLICT,
        // VERSION_CONFLICT, INVALID_EVENT, DELIVERY_FAILED, DELIVERY_UNKNOWN); el contenido del mensaje nunca se escribe.
        meters.counter("reservations.messaging.quarantined","reason",reason).increment();
        LOG.atWarn().addKeyValue("event","messaging.rejected").addKeyValue("messageId",id).addKeyValue("reason",reason).log("Mensaje en cuarentena");
    }
    private void persistQuarantine(UUID id,String safe,String reason,Instant now) {
        // Metadata only, never exception bodies or untrusted raw messages.
        db.update("INSERT INTO outbox_message(id,destination,payload,failure_code,occurred_at,next_attempt_at) VALUES (?,'DEAD',?::jsonb,?,?,?) ON CONFLICT(id,destination) DO UPDATE SET payload=EXCLUDED.payload,failure_code=EXCLUDED.failure_code,state='PENDING',attempts=0,next_attempt_at=EXCLUDED.next_attempt_at,published_at=NULL WHERE outbox_message.state='PUBLISHED'",id,safe,reason,Timestamp.from(now),Timestamp.from(now));
    }
    @Override public Optional<Work> claim(Instant now,Duration lease) {
        return tx.execute(s -> {
            var rows=db.queryForList("SELECT *, payload->>'correlationId' AS correlation_id, payload->>'type' AS message_type, payload->>'occurredAt' AS occurred_at_text FROM notification_work WHERE (state='PENDING' OR (state='IN_FLIGHT' AND lease_until<=?)) AND next_attempt_at<=? ORDER BY next_attempt_at,id FOR UPDATE SKIP LOCKED LIMIT 1",Timestamp.from(now),Timestamp.from(now));
            if(rows.isEmpty())return Optional.empty();var r=rows.getFirst();UUID id=(UUID)r.get("id"),token=UUID.randomUUID();int attempts=((Number)r.get("attempts")).intValue()+1;
            db.update("UPDATE notification_work SET state='IN_FLIGHT',attempts=?,claim_token=?,lease_until=? WHERE id=?",attempts,token,Timestamp.from(now.plus(lease)),id);
            return Optional.of(new Work(id,token,r.get("payload").toString(),attempts,MessageFields.uuid(r.get("correlation_id")),(String)r.get("message_type"),MessageFields.instant(r.get("occurred_at_text"))));
        });
    }
    @Override public boolean current(Work w) {
        return Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM notification_work w JOIN notification_inbox i ON i.id=w.id JOIN notification_cursor c ON c.reservation_id=i.reservation_id WHERE w.id=? AND w.claim_token=? AND c.version=i.reservation_version)",Boolean.class,w.id(),w.token()));
    }
    @Override public void completed(Work w,Instant now) { db.update("UPDATE notification_work SET state='DONE',completed_at=?,claim_token=NULL,lease_until=NULL WHERE id=? AND claim_token=?",Timestamp.from(now),w.id(),w.token()); }
    @Override public void failed(Work w,Instant next,boolean terminal,boolean unknown) {
        tx.executeWithoutResult(s -> {
            int changed=db.update("UPDATE notification_work SET state=?,next_attempt_at=?,claim_token=NULL,lease_until=NULL WHERE id=? AND claim_token=?",unknown?"UNKNOWN":terminal?"FAILED":"PENDING",Timestamp.from(next),w.id(),w.token());
            if(changed==1 && terminal)quarantine(w.id(),w.payload(),unknown?"DELIVERY_UNKNOWN":"DELIVERY_FAILED",next);
        });
    }
}
