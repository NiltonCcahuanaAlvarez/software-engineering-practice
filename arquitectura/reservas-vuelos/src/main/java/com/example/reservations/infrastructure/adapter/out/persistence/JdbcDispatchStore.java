package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.application.port.out.DispatchStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.stereotype.Component;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
@Component
public final class JdbcDispatchStore implements DispatchStore {
    private final JdbcTemplate db; private final TransactionTemplate tx;
    public JdbcDispatchStore(JdbcTemplate db, PlatformTransactionManager manager) { this.db=db;tx=new TransactionTemplate(manager); }
    @Override public Optional<Claim> claim(Instant now, Duration lease) {
        return tx.execute(s -> {
            var rows=db.queryForList("SELECT *, payload->>'correlationId' AS correlation_id, payload->>'type' AS message_type FROM outbox_message WHERE (state='PENDING' OR (state='IN_FLIGHT' AND lease_until<=?)) AND next_attempt_at<=? ORDER BY next_attempt_at,occurred_at,id FOR UPDATE SKIP LOCKED LIMIT 1",Timestamp.from(now),Timestamp.from(now));
            if(rows.isEmpty())return Optional.empty();
            var r=rows.getFirst(); UUID id=(UUID)r.get("id"), token=UUID.randomUUID(); String destination=(String)r.get("destination");
            int attempts=((Number)r.get("attempts")).intValue()+1;
            db.update("UPDATE outbox_message SET state='IN_FLIGHT',attempts=?,claim_token=?,lease_until=? WHERE id=? AND destination=?",attempts,token,Timestamp.from(now.plus(lease)),id,destination);
            return Optional.of(new Claim(id,destination,r.get("payload").toString(),token,attempts,MessageFields.uuid(r.get("correlation_id")),(String)r.get("message_type")));
        });
    }
    @Override public void published(Claim c,Instant now) {
        tx.executeWithoutResult(s -> {
            int updated=db.update("UPDATE outbox_message SET state='PUBLISHED',published_at=?,claim_token=NULL,lease_until=NULL WHERE id=? AND destination=? AND claim_token=?",Timestamp.from(now),c.id(),c.destination(),c.token());
            if(updated==1 && c.destination().equals("EVENT"))db.update("UPDATE reservation_outbox SET published_at=? WHERE id=?",Timestamp.from(now),c.id());
        });
    }
    @Override public void released(Claim c,Instant next) {
        // El intento se contó al reclamar; se devuelve porque el fallo fue del destino y no del mensaje.
        tx.executeWithoutResult(s -> db.update("UPDATE outbox_message SET state='PENDING',attempts=GREATEST(attempts-1,0),next_attempt_at=?,claim_token=NULL,lease_until=NULL WHERE id=? AND destination=? AND claim_token=?",Timestamp.from(next),c.id(),c.destination(),c.token()));
    }
    @Override public void failed(Claim c,Instant next,boolean terminal) {
        tx.executeWithoutResult(s -> {
            if(terminal && c.destination().equals("EVENT")) {
                // The dead-letter intent is durable even while RabbitMQ is unavailable.
                int changed=db.update("DELETE FROM outbox_message WHERE id=? AND destination='EVENT' AND claim_token=?",c.id(),c.token());
                if(changed==1)db.update("INSERT INTO outbox_message(id,destination,payload,failure_code,occurred_at,next_attempt_at) VALUES (?,'DEAD',?::jsonb,'PUBLICATION_FAILED',now(),?) ON CONFLICT(id,destination) DO UPDATE SET state='PENDING',attempts=0,next_attempt_at=EXCLUDED.next_attempt_at,published_at=NULL WHERE outbox_message.state='PUBLISHED'",c.id(),c.payload(),Timestamp.from(next));
            } else db.update("UPDATE outbox_message SET state='PENDING',next_attempt_at=?,claim_token=NULL,lease_until=NULL WHERE id=? AND destination=? AND claim_token=?",Timestamp.from(next),c.id(),c.destination(),c.token());
        });
    }
}
