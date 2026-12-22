package com.example.reservations.infrastructure.security;
import com.example.reservations.application.port.out.*;
import com.example.reservations.application.exception.ForbiddenOperationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
@Component
public final class JwtActorProvider implements ActorProvider {
    private static final String RESOLVED = JwtActorProvider.class.getName() + ".resolved";
    private final IdentityAccess access;
    public JwtActorProvider(IdentityAccess access) { this.access = access; }
    /** Identidad resuelta para una petición concreta; nunca se comparte entre peticiones ni entre tokens. */
    private record Resolved(String issuer, String subject, long userId) {}
    @Override public long currentUserId() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || !(authentication.getPrincipal() instanceof Jwt jwt))
            throw new ForbiddenOperationException();
        String issuer = jwt.getIssuer().toString(), subject = jwt.getSubject();
        // Un caso de uso consulta al actor varias veces (propiedad, validación, auditoría). La vinculación
        // se lee una sola vez por petición; así una vinculación deshabilitada rige desde la petición siguiente.
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null && request.getAttribute(RESOLVED, RequestAttributes.SCOPE_REQUEST) instanceof Resolved known
                && known.issuer().equals(issuer) && known.subject().equals(subject)) return known.userId();
        long userId = access.findUser(issuer, subject).orElseThrow(ForbiddenOperationException::new);
        if (request != null) request.setAttribute(RESOLVED, new Resolved(issuer, subject, userId), RequestAttributes.SCOPE_REQUEST);
        return userId;
    }
}
