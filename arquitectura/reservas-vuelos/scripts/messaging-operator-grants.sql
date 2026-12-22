-- DBA only. psql -v app_schema=... -v operator_role=... -f scripts/messaging-operator-grants.sql
-- Dedicated operator; do not grant this role to HTTP clients/runtime.
GRANT USAGE ON SCHEMA :"app_schema" TO :"operator_role";
GRANT SELECT, UPDATE ON :"app_schema".notification_work TO :"operator_role";
GRANT SELECT ON :"app_schema".notification_local_effect TO :"operator_role";
GRANT SELECT, INSERT ON :"app_schema".messaging_recovery TO :"operator_role";
GRANT EXECUTE ON FUNCTION :"app_schema".recover_notification(UUID,UUID) TO :"operator_role";
GRANT SELECT, INSERT ON :"app_schema".outbox_message TO :"operator_role";
GRANT SELECT ON :"app_schema".notification_inbox TO :"operator_role";
GRANT EXECUTE ON FUNCTION :"app_schema".recover_publication(UUID,UUID) TO :"operator_role";
