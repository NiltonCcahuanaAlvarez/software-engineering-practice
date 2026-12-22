package com.example.reservations.infrastructure.security;
import com.example.reservations.application.exception.ForbiddenOperationException;
import com.example.reservations.application.port.out.IdentityAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

class JwtActorProviderTest {
    private final AtomicInteger lookups = new AtomicInteger();
    private Optional<Long> bound = Optional.of(7L);
    private final IdentityAccess access = new IdentityAccess() {
        @Override public Optional<Long> findUser(String issuer, String subject) { lookups.incrementAndGet(); return bound; }
        @Override public boolean canUsePassengers(long userId, Set<Long> passengerIds) { return true; }
    };
    private final JwtActorProvider provider = new JwtActorProvider(access);

    @AfterEach void clear() { SecurityContextHolder.clearContext(); RequestContextHolder.resetRequestAttributes(); }

    private static Jwt token(String subject) {
        return Jwt.withTokenValue("test-only").header("alg", "RS256").issuer("https://issuer.example").subject(subject)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).build();
    }
    private static void authenticate(Jwt jwt) {
        // Como el filtro de Spring: con autoridades, el token queda autenticado.
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt,
                List.of(new SimpleGrantedAuthority("SCOPE_reservations:read"))));
    }
    private static void startRequest() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    }

    @Test void bindingIsReadOnceForTheWholeRequest() {
        startRequest(); authenticate(token("user-one"));
        assertThat(provider.currentUserId()).isEqualTo(7L);
        assertThat(provider.currentUserId()).isEqualTo(7L);
        assertThat(provider.currentUserId()).isEqualTo(7L);
        assertThat(lookups.get()).isEqualTo(1);
    }
    @Test void nothingSurvivesIntoTheNextRequest() {
        startRequest(); authenticate(token("user-one"));
        assertThat(provider.currentUserId()).isEqualTo(7L);
        RequestContextHolder.resetRequestAttributes();
        startRequest();
        bound = Optional.empty(); // la vinculación se deshabilitó entre peticiones
        assertThatThrownBy(provider::currentUserId).isInstanceOf(ForbiddenOperationException.class);
        assertThat(lookups.get()).isEqualTo(2);
    }
    @Test void aDifferentSubjectInTheSameRequestIsNeverServedFromTheMemo() {
        startRequest(); authenticate(token("user-one"));
        assertThat(provider.currentUserId()).isEqualTo(7L);
        bound = Optional.of(9L);
        authenticate(token("user-two"));
        assertThat(provider.currentUserId()).isEqualTo(9L);
        assertThat(lookups.get()).isEqualTo(2);
    }
    @Test void withoutAnHttpRequestEveryCallReadsTheBinding() {
        authenticate(token("user-one"));
        provider.currentUserId(); provider.currentUserId();
        assertThat(lookups.get()).isEqualTo(2);
    }
    @Test void unboundOrNonJwtCallersAreForbiddenAndAFailureIsNotMemoised() {
        startRequest(); authenticate(token("user-one"));
        bound = Optional.empty();
        assertThatThrownBy(provider::currentUserId).isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(provider::currentUserId).isInstanceOf(ForbiddenOperationException.class);
        assertThat(lookups.get()).isEqualTo(2);
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("someone", "secret", "ROLE_X"));
        assertThatThrownBy(provider::currentUserId).isInstanceOf(ForbiddenOperationException.class);
        SecurityContextHolder.clearContext();
        assertThatThrownBy(provider::currentUserId).isInstanceOf(ForbiddenOperationException.class);
    }
}
