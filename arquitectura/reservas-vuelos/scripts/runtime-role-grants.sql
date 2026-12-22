-- Plantilla de aprovisionamiento DBA, posterior a Flyway V3. No crea usuarios/contraseñas.
-- psql ... -v runtime_role=ROL_REAL -v app_schema=ESQUEMA_REAL -f scripts/runtime-role-grants.sql
-- El rol debe ser dedicado, no propietario, NOSUPERUSER NOCREATEDB NOCREATEROLE y sin membresías elevadas.
GRANT USAGE ON SCHEMA :"app_schema" TO :"runtime_role";
GRANT SELECT ON :"app_schema".usuario, :"app_schema".pasajero, :"app_schema".itinerario,
    :"app_schema".itinerario_segmento, :"app_schema".segmento,
    :"app_schema".identity_binding, :"app_schema".usuario_pasajero_permiso TO :"runtime_role";
GRANT SELECT, INSERT, UPDATE ON :"app_schema".reserva TO :"runtime_role";
GRANT SELECT, INSERT, DELETE ON :"app_schema".reserva_pasajero TO :"runtime_role";
GRANT INSERT ON :"app_schema".reservation_outbox, :"app_schema".reservation_security_audit TO :"runtime_role";
GRANT USAGE, SELECT ON SEQUENCE :"app_schema".reserva_id_seq TO :"runtime_role";

-- Same-process relay: minimal additional dispatch privileges; no change to audit grants.
GRANT SELECT, UPDATE ON :"app_schema".reservation_outbox TO :"runtime_role";
GRANT SELECT, INSERT, UPDATE, DELETE ON :"app_schema".outbox_message TO :"runtime_role";
-- Reference notification consumer (disable in prod until a real delivery service exists).
GRANT SELECT, INSERT, UPDATE ON :"app_schema".notification_inbox, :"app_schema".notification_cursor,
    :"app_schema".notification_work, :"app_schema".notification_local_effect TO :"runtime_role";
