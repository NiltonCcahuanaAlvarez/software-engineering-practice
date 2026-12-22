package com.example.reservations.application.port.out;
import java.util.Optional;
import java.util.Set;
public interface IdentityAccess {
    Optional<Long> findUser(String issuer, String subject);
    boolean canUsePassengers(long userId, Set<Long> passengerIds);
}
