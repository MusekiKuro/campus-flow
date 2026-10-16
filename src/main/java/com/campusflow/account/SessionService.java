package com.campusflow.account;

import static com.campusflow.security.SecurityUtils.JWT_ALGORITHM;
import static com.campusflow.security.SecurityUtils.USER_ID_CLAIM;

import com.campusflow.access.Actor;
import com.campusflow.access.GlobalRoleResolver;
import com.campusflow.domain.SessionRecord;
import com.campusflow.domain.User;
import com.campusflow.repository.SessionRecordRepository;
import com.campusflow.repository.UserRepository;
import com.campusflow.shared.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SessionService {
    private final UserRepository users;
    private final SessionRecordRepository sessions;
    private final PasswordEncoder passwords;
    private final JwtEncoder encoder;
    private final GlobalRoleResolver roles;
    private final Clock clock;

    public SessionService(UserRepository users, SessionRecordRepository sessions, PasswordEncoder passwords,
            JwtEncoder encoder, GlobalRoleResolver roles, Clock clock) {
        this.users = users; this.sessions = sessions; this.passwords = passwords; this.encoder = encoder;
        this.roles = roles; this.clock = clock;
    }

    @Transactional
    public LoginResult login(String email, String password) {
        PasswordPolicy.check(password);
        User user = users.findOneWithAuthoritiesByEmailIgnoreCase(email.strip().toLowerCase(Locale.ROOT))
            .orElseThrow(ApiException::unauthorized);
        if (!user.isActivated() || user.getDeletedAt() != null || !passwords.matches(password, user.getPassword()))
            throw ApiException.unauthorized();
        roles.fromAuthorities(user.getAuthorities());
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        Instant expiresAt = now.plus(8, ChronoUnit.HOURS);
        UUID sid = UUID.randomUUID();
        SessionRecord record = new SessionRecord();
        record.setSessionId(sid); record.setUserId(user.getId()); record.setCreatedAt(now);
        record.setExpiresAt(expiresAt);
        sessions.saveAndFlush(record);
        JwtClaimsSet claims = JwtClaimsSet.builder().issuedAt(now).expiresAt(expiresAt)
            .subject(user.getLogin()).claim(USER_ID_CLAIM, user.getId()).claim("sid", sid.toString()).build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(JWT_ALGORITHM).build(), claims)).getTokenValue();
        return new LoginResult(token, expiresAt);
    }

    @Transactional
    public void logout(Actor actor) {
        SessionRecord session = sessions.findBySessionId(actor.sessionId()).orElseThrow(ApiException::unauthorized);
        if (!session.getUserId().equals(actor.userId()) || session.getRevokedAt() != null) throw ApiException.unauthorized();
        session.setRevokedAt(clock.instant());
    }
}
