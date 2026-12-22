package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.application.port.out.IdentityAccess;
import com.example.reservations.infrastructure.resilience.RequestBudget;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.util.*;
@Component
public final class IdentityAccessPersistenceAdapter implements IdentityAccess {
    private final JdbcTemplate jdbc;
    public IdentityAccessPersistenceAdapter(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    @Override public Optional<Long> findUser(String issuer, String subject) {
        RequestBudget.checkpoint();
        long started = System.nanoTime();
        try {
            return jdbc.query("SELECT usuario_id FROM identity_binding WHERE issuer=? AND subject=? AND enabled=true",
                    (rs, row) -> rs.getLong(1), issuer, subject).stream().findFirst();
        } finally { RequestBudget.chargeStage(RequestBudget.Stage.READS, System.nanoTime() - started); } // auditoría O-15
    }
    @Override public boolean canUsePassengers(long userId, Set<Long> passengerIds) {
        if (passengerIds.isEmpty() || passengerIds.size() > 9) return false;
        RequestBudget.checkpoint();
        String slots = String.join(",", Collections.nCopies(passengerIds.size(), "?"));
        List<Object> args = new ArrayList<>(); args.add(userId); args.addAll(passengerIds);
        long started = System.nanoTime();
        try {
            Long count = jdbc.queryForObject("SELECT count(*) FROM usuario_pasajero_permiso WHERE usuario_id=? AND pasajero_id IN (" + slots + ")", Long.class, args.toArray());
            return count != null && count == passengerIds.size();
        } finally { RequestBudget.chargeStage(RequestBudget.Stage.READS, System.nanoTime() - started); }
    }
}
