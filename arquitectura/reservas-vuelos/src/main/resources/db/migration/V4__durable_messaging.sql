-- Existing reservation_outbox remains the atomic event/audit history.
CREATE TABLE outbox_message (
 id UUID NOT NULL, destination VARCHAR(8) NOT NULL CHECK(destination IN ('EVENT','DEAD')),
 payload JSONB NOT NULL, failure_code VARCHAR(32), state VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK(state IN ('PENDING','IN_FLIGHT','PUBLISHED','LEGACY_REVIEW')),
 attempts INTEGER NOT NULL DEFAULT 0, next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 lease_until TIMESTAMPTZ, claim_token UUID, occurred_at TIMESTAMPTZ NOT NULL, published_at TIMESTAMPTZ,
 PRIMARY KEY(id,destination)
);
CREATE INDEX idx_dispatch_pending ON outbox_message(next_attempt_at,occurred_at) WHERE state IN ('PENDING','IN_FLIGHT');
-- Never fabricate historic recipients/itineraries/correlation IDs.
INSERT INTO outbox_message(id,destination,payload,state,occurred_at)
 SELECT id,'EVENT',payload,'LEGACY_REVIEW',occurred_at FROM reservation_outbox WHERE published_at IS NULL;
CREATE TABLE notification_inbox (
 id UUID PRIMARY KEY, semantic_key VARCHAR(512) NOT NULL, received_at TIMESTAMPTZ NOT NULL,
 reservation_id VARCHAR(19) NOT NULL, reservation_version BIGINT NOT NULL
);
CREATE TABLE notification_cursor (reservation_id VARCHAR(19) PRIMARY KEY, version BIGINT NOT NULL);
CREATE TABLE notification_work (
 id UUID PRIMARY KEY REFERENCES notification_inbox(id), payload JSONB NOT NULL,
 failure_code VARCHAR(32), state VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK(state IN ('PENDING','IN_FLIGHT','DONE','SUPERSEDED','FAILED','UNKNOWN')),
 attempts INTEGER NOT NULL DEFAULT 0, next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 lease_until TIMESTAMPTZ, claim_token UUID, completed_at TIMESTAMPTZ
);
CREATE INDEX idx_notification_work_pending ON notification_work(next_attempt_at) WHERE state IN ('PENDING','IN_FLIGHT');
-- Local reference effect, NOT an email delivery receipt.
CREATE TABLE notification_local_effect(id UUID PRIMARY KEY, accepted_at TIMESTAMPTZ NOT NULL DEFAULT now());
CREATE TABLE messaging_recovery (
 request_id UUID PRIMARY KEY, message_id UUID NOT NULL, operator_name TEXT NOT NULL,
 occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(), action VARCHAR(24) NOT NULL
);
CREATE FUNCTION recover_notification(p_id UUID,p_request UUID) RETURNS BOOLEAN LANGUAGE plpgsql AS $$
DECLARE changed INTEGER;
BEGIN
 IF EXISTS(SELECT 1 FROM messaging_recovery WHERE request_id=p_request) THEN RETURN FALSE; END IF;
 UPDATE notification_work SET state='PENDING',attempts=0,next_attempt_at=now(),claim_token=NULL,lease_until=NULL
 WHERE id=p_id AND state='FAILED' AND NOT EXISTS(SELECT 1 FROM notification_local_effect WHERE id=p_id);
 GET DIAGNOSTICS changed=ROW_COUNT;
 IF changed=0 THEN RETURN FALSE; END IF;
 INSERT INTO messaging_recovery(request_id,message_id,operator_name,action) VALUES(p_request,p_id,current_user,'REACTIVATE_WORK');
 RETURN TRUE;
END $$;
REVOKE ALL ON FUNCTION recover_notification(UUID,UUID) FROM PUBLIC;

CREATE FUNCTION recover_publication(p_id UUID,p_request UUID) RETURNS BOOLEAN LANGUAGE plpgsql AS $$
DECLARE changed INTEGER;
BEGIN
 IF EXISTS(SELECT 1 FROM messaging_recovery WHERE request_id=p_request) THEN RETURN FALSE; END IF;
 IF EXISTS(SELECT 1 FROM notification_inbox WHERE id=p_id) THEN RETURN FALSE; END IF;
 INSERT INTO outbox_message(id,destination,payload,occurred_at)
 SELECT id,'EVENT',payload,occurred_at FROM outbox_message
 WHERE id=p_id AND destination='DEAD' AND state='PUBLISHED'
   AND payload->>'source'='reservations' AND occurred_at>=now()-interval '30 days'
 ON CONFLICT DO NOTHING;
 GET DIAGNOSTICS changed=ROW_COUNT;
 IF changed=0 THEN RETURN FALSE; END IF;
 INSERT INTO messaging_recovery(request_id,message_id,operator_name,action) VALUES(p_request,p_id,current_user,'REPLAY_PUBLICATION');
 RETURN TRUE;
END $$;
REVOKE ALL ON FUNCTION recover_publication(UUID,UUID) FROM PUBLIC;
