package com.campusflow.account;

import com.campusflow.access.Actor;
import com.campusflow.access.GlobalRoleResolver;
import com.campusflow.domain.SessionRecord;
import com.campusflow.domain.User;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.repository.SessionRecordRepository;
import com.campusflow.repository.UserRepository;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The JWT is only a signed session handle; current permissions come from the database. */
@Component
public class SessionGuard implements Converter<Jwt, JwtAuthenticationToken> {
    private final SessionRecordRepository sessions;
    private final UserRepository users;
    private final GlobalRoleResolver roles;
    private final Clock clock;

    public SessionGuard(SessionRecordRepository sessions, UserRepository users, GlobalRoleResolver roles, Clock clock) {
        this.sessions = sessions; this.users = users; this.roles = roles; this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public JwtAuthenticationToken convert(Jwt jwt) {
        try {
            UUID sid = UUID.fromString(jwt.getClaimAsString("sid"));
            Number userId = jwt.getClaim("userId");
            if (userId == null || jwt.getExpiresAt() == null || !clock.instant().isBefore(jwt.getExpiresAt())) throw invalid();
            SessionRecord session = sessions.findBySessionId(sid).orElseThrow(SessionGuard::invalid);
            if (session.getRevokedAt() != null || !clock.instant().isBefore(session.getExpiresAt()) ||
                !session.getExpiresAt().equals(jwt.getExpiresAt()) || !session.getUserId().equals(userId.longValue())) throw invalid();
            User user = users.findOneWithAuthoritiesById(userId.longValue()).orElseThrow(SessionGuard::invalid);
            if (!user.isActivated() || user.getDeletedAt() != null || !user.getLogin().equals(jwt.getSubject())) throw invalid();
            GlobalRole role = roles.fromAuthorities(user.getAuthorities());
            return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_" + role.name())), user.getLogin());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw invalid();
        }
    }

    public Actor currentActor() {
        if (!(SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken authentication)) throw invalid();
        Jwt jwt = authentication.getToken();
        GlobalRole role = GlobalRole.valueOf(authentication.getAuthorities().iterator().next().getAuthority().substring(5));
        return new Actor(((Number) jwt.getClaim("userId")).longValue(), role, UUID.fromString(jwt.getClaimAsString("sid")));
    }

    private static OAuth2AuthenticationException invalid() {
        return new OAuth2AuthenticationException(new OAuth2Error("invalid_token", "Invalid session", null));
    }
}
