-- DBA/maintenance role only, not HTTP runtime. Run in the intended application schema.
-- Unresolved work and dead letters are never deleted by this retention procedure.
BEGIN;
DELETE FROM notification_work w USING notification_inbox i WHERE w.id=i.id
 AND w.state IN ('DONE','SUPERSEDED') AND i.received_at<now()-interval '90 days';
DELETE FROM notification_inbox i WHERE received_at<now()-interval '90 days'
 AND NOT EXISTS(SELECT 1 FROM notification_work w WHERE w.id=i.id);
DELETE FROM notification_local_effect e WHERE accepted_at<now()-interval '90 days'
 AND NOT EXISTS(SELECT 1 FROM notification_inbox i WHERE i.id=e.id);
DELETE FROM outbox_message WHERE destination='EVENT' AND state='PUBLISHED' AND published_at<now()-interval '7 days';
COMMIT;
