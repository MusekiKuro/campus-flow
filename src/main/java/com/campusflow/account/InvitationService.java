package com.campusflow.account;

import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.shared.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Invitation-only registration: admin-issued, single-use, hashed, expiring tokens. */
@Service
public class InvitationService {

    static final String PENDING = "PENDING";
    static final String ACCEPTED = "ACCEPTED";
    static final String REVOKED = "REVOKED";
    static final String EXPIRED = "EXPIRED";
    private static final Set<String> STATUSES = Set.of(PENDING, ACCEPTED, REVOKED, EXPIRED);
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    private static final String COLUMNS =
        "id,email,role,preferred_locale,status,expires_at,created_at,created_by_user_id,accepted_at,revoked_at,version";

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final boolean inviteRequired;
    private final int ttlDays;
    private final String publicUrl;

    public InvitationService(
        JdbcTemplate jdbc,
        Clock clock,
        PlatformTransactionManager transactionManager,
        @Value("${campusflow.registration.invite-required:true}") boolean inviteRequired,
        @Value("${campusflow.registration.invitation-ttl-days:7}") int ttlDays,
        @Value("${campusflow.registration.public-url:${jhipster.mail.base-url:}}") String publicUrl
    ) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.inviteRequired = inviteRequired;
        this.ttlDays = Math.max(1, ttlDays);
        this.publicUrl = publicUrl == null ? "" : publicUrl.strip().replaceAll("/+$", "");
    }

    boolean inviteRequired() {
        return inviteRequired;
    }

    int ttlDays() {
        return ttlDays;
    }

    String link(String token) {
        return publicUrl + "/register?invite=" + token;
    }

    /** A freshly issued invitation together with its one-time token. */
    record Issued(InvitationDTO invitation, String token) {
        @Override
        public String toString() {
            return "Issued[invitation=" + invitation + ", token=<redacted>]";
        }
    }

    /** Locked, still valid invitation inside the registering transaction. */
    record Pending(long id, String email, GlobalRole role, String preferredLocale) {}

    Issued create(Actor actor, String email, GlobalRole role, String locale) {
        String normalized = InvitationTokens.normalizeEmail(email);
        return tx.execute(status -> issue(actor, normalized, role, locale));
    }

    InvitationBatchResult createBatch(
        Actor actor,
        List<String> emails,
        GlobalRole role,
        String locale,
        java.util.function.Function<Issued, InvitationIssuedDTO> publisher
    ) {
        List<InvitationBatchItemDTO> items = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int created = 0;
        for (String raw : emails) {
            String email = InvitationTokens.normalizeEmail(raw);
            if (email.isEmpty() || email.length() > 254 || !EMAIL.matcher(email).matches()) {
                items.add(new InvitationBatchItemDTO(email, false, "invitation.emailInvalid", null));
            } else if (!seen.add(email)) {
                items.add(new InvitationBatchItemDTO(email, false, "invitation.duplicateInBatch", null));
            } else {
                try {
                    Issued issued = tx.execute(status -> issue(actor, email, role, locale));
                    items.add(new InvitationBatchItemDTO(email, true, null, publisher.apply(issued)));
                    created++;
                } catch (ApiException exception) {
                    items.add(new InvitationBatchItemDTO(email, false, exception.code(), null));
                }
            }
        }
        return new InvitationBatchResult(items, created, items.size() - created);
    }

    private Issued issue(Actor actor, String email, GlobalRole role, String locale) {
        if (!EMAIL.matcher(email).matches() || email.length() > 254) throw new ApiException(HttpStatus.BAD_REQUEST, "request.invalid");
        Boolean registered = jdbc.queryForObject("select exists(select 1 from jhi_user where lower(email)=?)", Boolean.class, email);
        if (Boolean.TRUE.equals(registered)) throw ApiException.conflict("invitation.alreadyRegistered");
        Instant now = clock.instant();
        jdbc.update(
            "update cf_invitation set status='EXPIRED', version=version+1 where email=? and status='PENDING' and expires_at<=?",
            email,
            Timestamp.from(now)
        );
        String token = InvitationTokens.generate();
        try {
            InvitationDTO dto = jdbc.queryForObject(
                "insert into cf_invitation(email,role,preferred_locale,token_hash,expires_at,created_by_user_id) values (?,?,?,?,?,?) returning " +
                    COLUMNS,
                (rs, row) -> map(rs, now),
                email,
                role.name(),
                locale,
                InvitationTokens.hash(token),
                Timestamp.from(now.plus(Duration.ofDays(ttlDays))),
                actor.userId()
            );
            return new Issued(dto, token);
        } catch (DuplicateKeyException exception) {
            throw ApiException.conflict("invitation.duplicate");
        }
    }

    @Transactional(readOnly = true)
    public PageInvitationDTO list(int page, int size, String status) {
        if (page < 0 || size < 1 || size > 100) throw new ApiException(HttpStatus.BAD_REQUEST, "request.invalid");
        if (status != null && !STATUSES.contains(status)) throw new ApiException(HttpStatus.BAD_REQUEST, "request.invalid");
        Instant now = clock.instant();
        Timestamp stamp = Timestamp.from(now);
        List<Object> filter = new ArrayList<>();
        String where = "";
        if (PENDING.equals(status)) {
            where = " where status='PENDING' and expires_at>?";
            filter.add(stamp);
        } else if (EXPIRED.equals(status)) {
            where = " where (status='EXPIRED' or (status='PENDING' and expires_at<=?))";
            filter.add(stamp);
        } else if (status != null) {
            where = " where status='" + status + "'";
        }
        Long total = jdbc.queryForObject("select count(*) from cf_invitation" + where, Long.class, filter.toArray());
        List<Object> pageArgs = new ArrayList<>(filter);
        pageArgs.add(size);
        pageArgs.add((long) page * size);
        List<InvitationDTO> content = jdbc.query(
            "select " + COLUMNS + " from cf_invitation" + where + " order by created_at desc, id desc limit ? offset ?",
            (rs, row) -> map(rs, now),
            pageArgs.toArray()
        );
        long count = total == null ? 0 : total;
        return new PageInvitationDTO(content, page, size, count, (int) ((count + size - 1) / size));
    }

    InvitationDTO revoke(long id) {
        return tx.execute(status -> {
            Instant now = clock.instant();
            InvitationDTO current = lock(id, now);
            if (!PENDING.equals(current.status())) throw ApiException.conflict("invitation.notRevocable");
            return jdbc.queryForObject(
                "update cf_invitation set status='REVOKED', revoked_at=?, version=version+1 where id=? returning " + COLUMNS,
                (rs, row) -> map(rs, now),
                Timestamp.from(now),
                id
            );
        });
    }

    Issued resend(long id) {
        return tx.execute(status -> {
            Instant now = clock.instant();
            InvitationDTO current = lock(id, now);
            if (ACCEPTED.equals(current.status()) || REVOKED.equals(current.status())) throw ApiException.conflict(
                "invitation.notResendable"
            );
            String token = InvitationTokens.generate();
            try {
                InvitationDTO dto = jdbc.queryForObject(
                    "update cf_invitation set token_hash=?, status='PENDING', expires_at=?, version=version+1 where id=? returning " +
                        COLUMNS,
                    (rs, row) -> map(rs, now),
                    InvitationTokens.hash(token),
                    Timestamp.from(now.plus(Duration.ofDays(ttlDays))),
                    id
                );
                return new Issued(dto, token);
            } catch (DuplicateKeyException exception) {
                throw ApiException.conflict("invitation.duplicate");
            }
        });
    }

    private InvitationDTO lock(long id, Instant now) {
        List<InvitationDTO> rows = jdbc.query(
            "select " + COLUMNS + " from cf_invitation where id=? for update",
            (rs, row) -> map(rs, now),
            id
        );
        if (rows.isEmpty()) throw ApiException.notFound();
        return rows.get(0);
    }

    /** Public preview; every failure collapses into the same answer. */
    @Transactional(readOnly = true)
    public InvitationPreviewDTO preview(String token) {
        if (!InvitationTokens.wellFormed(token)) throw invalid();
        Instant now = clock.instant();
        List<InvitationPreviewDTO> rows = jdbc.query(
            "select email,role,preferred_locale from cf_invitation where token_hash=? and status='PENDING' and expires_at>?",
            (rs, row) -> new InvitationPreviewDTO(rs.getString(1), GlobalRole.valueOf(rs.getString(2)), rs.getString(3)),
            InvitationTokens.hash(token),
            Timestamp.from(now)
        );
        if (rows.isEmpty()) throw invalid();
        return rows.get(0);
    }

    /** Locks the invitation row; a concurrent second acceptance waits and then sees it consumed. */
    Optional<Pending> lockPending(String token) {
        if (!InvitationTokens.wellFormed(token)) return Optional.empty();
        List<Pending> rows = jdbc.query(
            "select id,email,role,preferred_locale from cf_invitation where token_hash=? and status='PENDING' and expires_at>? for update",
            (rs, row) -> new Pending(rs.getLong(1), rs.getString(2), GlobalRole.valueOf(rs.getString(3)), rs.getString(4)),
            InvitationTokens.hash(token),
            Timestamp.from(clock.instant())
        );
        return rows.stream().findFirst();
    }

    void markAccepted(Pending invitation, long userId) {
        int updated = jdbc.update(
            "update cf_invitation set status='ACCEPTED', accepted_user_id=?, accepted_at=?, version=version+1 where id=? and status='PENDING'",
            userId,
            Timestamp.from(clock.instant()),
            invitation.id()
        );
        if (updated != 1) throw new ApiException(HttpStatus.FORBIDDEN, "registration.inviteRequired");
    }

    static ApiException invalid() {
        return new ApiException(HttpStatus.NOT_FOUND, "invitation.invalid");
    }

    /** A pending invitation past its deadline is reported as EXPIRED without a background job. */
    static String effectiveStatus(String stored, Instant expiresAt, Instant now) {
        return PENDING.equals(stored) && !expiresAt.isAfter(now) ? EXPIRED : stored;
    }

    private static InvitationDTO map(ResultSet rs, Instant now) throws SQLException {
        Instant expires = rs.getTimestamp("expires_at").toInstant();
        Timestamp accepted = rs.getTimestamp("accepted_at");
        Timestamp revoked = rs.getTimestamp("revoked_at");
        long creator = rs.getLong("created_by_user_id");
        return new InvitationDTO(
            rs.getLong("id"),
            rs.getString("email"),
            GlobalRole.valueOf(rs.getString("role")),
            rs.getString("preferred_locale"),
            effectiveStatus(rs.getString("status"), expires, now),
            expires,
            rs.getTimestamp("created_at").toInstant(),
            creator,
            accepted == null ? null : accepted.toInstant(),
            revoked == null ? null : revoked.toInstant(),
            rs.getLong("version")
        );
    }
}
