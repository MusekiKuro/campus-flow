package com.campusflow.notification;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Owns the short database transactions around email delivery claims and results. */
@Service
public class NotificationEmailDeliveryState {

    private static final long CLAIM_LEASE_SECONDS = 30;
    private final JdbcTemplate jdbc;
    private final Instant sendNotBefore;

    public NotificationEmailDeliveryState(JdbcTemplate jdbc) {
        this(jdbc, (Instant) null);
    }

    /** Explicit immutable cohort boundary for isolated callers; null retains local-fake behavior. */
    public NotificationEmailDeliveryState(JdbcTemplate jdbc, Instant sendNotBefore) {
        this.jdbc = jdbc;
        this.sendNotBefore = sendNotBefore;
    }

    @Autowired
    public NotificationEmailDeliveryState(
        JdbcTemplate jdbc,
        @Value("${campusflow.notifications.email.provider:local-fake}") String provider,
        @Value("${campusflow.notifications.email.enabled:false}") boolean enabled,
        @Value("${campusflow.notifications.email.send-not-before:}") String sendNotBefore
    ) {
        this(jdbc, productionBoundary(provider, enabled, sendNotBefore));
    }

    private static Instant productionBoundary(String provider, boolean enabled, String configured) {
        if (!"resend".equals(provider)) return null;
        if (configured == null || configured.isBlank()) {
            if (enabled) throw new IllegalArgumentException("Enabled Resend notification email requires send-not-before in UTC");
            return null;
        }
        try {
            if (!configured.endsWith("Z")) throw new IllegalArgumentException("UTC Z suffix is required");
            Instant boundary = Instant.parse(configured);
            // PostgreSQL timestamps preserve microseconds; silently rounding a finer boundary can admit old rows.
            if (boundary.getNano() % 1_000 != 0) throw new IllegalArgumentException("Microsecond precision is required");
            Timestamp.from(boundary);
            return boundary;
        } catch (RuntimeException invalidBoundary) {
            throw new IllegalArgumentException("Resend send-not-before must be an ISO-8601 UTC instant with at most microsecond precision");
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void expireAmbiguousDeliveries(long minimumRetryWindowMillis) {
        updateEligible(
            "update cf_notification_delivery set next_attempt_at=null,last_error=case " +
                "when idempotency_expires_at is null or idempotency_expires_at<=now() then 'IDEMPOTENCY_WINDOW_EXPIRED' " +
                "else 'IDEMPOTENCY_WINDOW_TOO_SHORT' end,version=version+1,updated_at=now() " +
                "where channel='EMAIL' and status='UNKNOWN' and next_attempt_at<=now() and " +
                "(idempotency_expires_at is null or idempotency_expires_at<=now()+(? * interval '1 millisecond'))",
            minimumRetryWindowMillis
        );
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public List<Long> dueIds(int limit, long minimumRetryWindowMillis) {
        if (limit <= 0) throw new IllegalArgumentException("Email batch limit must be positive");
        return jdbc.queryForList(
            "select d.id from cf_notification_delivery d where d.channel='EMAIL' and " +
                "d.status in ('PENDING','RETRYABLE','UNKNOWN') and d.next_attempt_at<=now() and d.email_message_json is not null and " +
                "(d.status<>'UNKNOWN' or (d.idempotency_expires_at is not null and " +
                "d.idempotency_expires_at>now()+(? * interval '1 millisecond'))) and " +
                cohortPredicate("d") +
                " order by d.next_attempt_at,d.id limit " +
                limit,
            Long.class,
            cohortArguments(minimumRetryWindowMillis)
        );
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<ClaimedEmail> claim(long deliveryId, long gatewayWindowMillis, long minimumRetryWindowMillis) {
        return claim(deliveryId, gatewayWindowMillis, minimumRetryWindowMillis, null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<ClaimedEmail> claim(long deliveryId, long gatewayWindowMillis, long minimumRetryWindowMillis, EmailGateway gateway) {
        List<EnvelopeCandidate> candidates = jdbc.query(
            "select d.id,d.notification_id,n.recipient_id,d.delivery_key,d.status," +
                "d.attempt_count,d.version,d.email_message_json::text as email_message_json," +
                "d.email_message_json->>'_deliveryGateway' as gateway_identity,d.first_attempt_at is not null as attempted," +
                "d.idempotency_expires_at>now()+(? * interval '1 millisecond') as enough_window " +
                "from cf_notification_delivery d " +
                "join cf_notification n on n.id=d.notification_id where d.id=? and d.channel='EMAIL' " +
                "and d.status in ('PENDING','RETRYABLE','UNKNOWN') and d.next_attempt_at<=now() " +
                "and d.email_message_json is not null and (d.status<>'UNKNOWN' or " +
                "(d.idempotency_expires_at is not null and " +
                "d.idempotency_expires_at>now()+(? * interval '1 millisecond'))) and " +
                cohortPredicate("d") +
                " for update of d skip locked",
            (rs, row) ->
                new EnvelopeCandidate(
                    new ClaimedEmail(
                        rs.getLong("id"),
                        rs.getLong("notification_id"),
                        rs.getLong("recipient_id"),
                        rs.getString("delivery_key"),
                        rs.getString("status"),
                        rs.getInt("attempt_count"),
                        rs.getLong("version"),
                        rs.getString("email_message_json")
                    ),
                    rs.getString("gateway_identity"),
                    rs.getBoolean("attempted"),
                    rs.getBoolean("enough_window")
                ),
            cohortArguments(minimumRetryWindowMillis, deliveryId, minimumRetryWindowMillis)
        );
        if (candidates.isEmpty()) return Optional.empty();

        EnvelopeCandidate envelope = candidates.get(0);
        ClaimedEmail candidate = envelope.email();
        String identity = null;
        if (gateway != null) {
            try {
                identity = gateway.deliveryIdentity(candidate.immutableEnvelope());
                if (identity == null || identity.isBlank()) throw new IllegalArgumentException("Missing gateway identity");
            } catch (RuntimeException invalidEnvelope) {
                stopCandidate(candidate, "EMAIL_ENVELOPE_CANNOT_BE_BOUND");
                return Optional.empty();
            }
            boolean attempted = envelope.attempted() || candidate.attemptCount() > 0 || "UNKNOWN".equals(candidate.previousStatus());
            if (
                (envelope.gatewayIdentity() != null && !identity.equals(envelope.gatewayIdentity())) ||
                (gateway.requiresBoundEnvelope() && attempted && envelope.gatewayIdentity() == null)
            ) {
                stopCandidate(candidate, "EMAIL_GATEWAY_OR_PAYLOAD_CHANGED");
                return Optional.empty();
            }
            // Even definite rejections may only retry in the original production window. Never extend it.
            if (gateway.requiresBoundEnvelope() && attempted && !envelope.enoughWindow()) {
                stopCandidate(candidate, "IDEMPOTENCY_WINDOW_EXPIRED_OR_TOO_SHORT");
                return Optional.empty();
            }
        }
        int updated = updateEligible(
            "update cf_notification_delivery set status='UNKNOWN',attempt_count=attempt_count+1," +
                "first_attempt_at=coalesce(first_attempt_at,now())," +
                "idempotency_expires_at=coalesce(idempotency_expires_at,now()+(? * interval '1 millisecond'))," +
                "email_message_json=case when ?::text is null then email_message_json " +
                "else jsonb_set(email_message_json,'{_deliveryGateway}',to_jsonb(?::text)) end," +
                "next_attempt_at=now()+(? * interval '1 second'),last_error='EMAIL_ATTEMPT_CLAIMED'," +
                "version=version+1,updated_at=now() " +
                "where id=? and version=? and channel='EMAIL' and status in ('PENDING','RETRYABLE','UNKNOWN')",
            gatewayWindowMillis,
            identity,
            identity,
            CLAIM_LEASE_SECONDS,
            candidate.deliveryId(),
            candidate.version()
        );
        if (updated != 1) return Optional.empty();

        return Optional.of(
            new ClaimedEmail(
                candidate.deliveryId(),
                candidate.notificationId(),
                candidate.recipientId(),
                candidate.deliveryKey(),
                candidate.previousStatus(),
                candidate.attemptCount() + 1,
                candidate.version() + 1,
                candidate.immutableEnvelope()
            )
        );
    }

    private void stopCandidate(ClaimedEmail candidate, String reason) {
        int changed = updateEligible(
            "update cf_notification_delivery set status='UNKNOWN',sent_at=null,next_attempt_at=null," +
                "last_error=?,version=version+1,updated_at=now() where id=? and version=? and channel='EMAIL'",
            reason,
            candidate.deliveryId(),
            candidate.version()
        );
        requireClaimChange(changed);
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public boolean hasSufficientUnknownWindow(ClaimedEmail claim, long minimumRetryWindowMillis) {
        Boolean available = jdbc.queryForObject(
            "select exists(select 1 from cf_notification_delivery d where d.id=? and " +
                "d.channel='EMAIL' and d.status='UNKNOWN' and d.version=? and " +
                "d.idempotency_expires_at>now()+(? * interval '1 millisecond') and " +
                cohortPredicate("d") +
                ")",
            Boolean.class,
            cohortArguments(claim.deliveryId(), claim.version(), minimumRetryWindowMillis)
        );
        return Boolean.TRUE.equals(available);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void stopUnknownForInsufficientWindow(ClaimedEmail claim) {
        int changed = updateEligible(
            "update cf_notification_delivery set next_attempt_at=null,last_error=case " +
                "when idempotency_expires_at>now() then 'IDEMPOTENCY_WINDOW_TOO_SHORT' " +
                "else 'IDEMPOTENCY_WINDOW_EXPIRED' end,version=version+1,updated_at=now() " +
                "where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
            claim.deliveryId(),
            claim.version()
        );
        requireClaimChange(changed);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void deferWithoutNetwork(ClaimedEmail claim, String error, long minimumRetryWindowMillis) {
        int delaySeconds = Math.min(3600, 1 << Math.min(11, Math.max(0, claim.attemptCount() - 1)));
        int changed;
        if ("UNKNOWN".equals(claim.previousStatus())) {
            changed = updateEligible(
                "update cf_notification_delivery set status='UNKNOWN',sent_at=null," +
                    "next_attempt_at=case when idempotency_expires_at>now()+((? * interval '1 second')+" +
                    "(? * interval '1 millisecond')) then now()+(? * interval '1 second') else null end," +
                    "last_error=case when idempotency_expires_at>now()+((? * interval '1 second')+" +
                    "(? * interval '1 millisecond')) then ? when idempotency_expires_at>now() " +
                    "then 'IDEMPOTENCY_WINDOW_TOO_SHORT' else 'IDEMPOTENCY_WINDOW_EXPIRED' end," +
                    "version=version+1,updated_at=now() where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
                delaySeconds,
                minimumRetryWindowMillis,
                delaySeconds,
                delaySeconds,
                minimumRetryWindowMillis,
                error,
                claim.deliveryId(),
                claim.version()
            );
        } else {
            changed = updateEligible(
                "update cf_notification_delivery set status='RETRYABLE',sent_at=null," +
                    "next_attempt_at=now()+(? * interval '1 second'),last_error=?,version=version+1,updated_at=now() " +
                    "where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
                delaySeconds,
                error,
                claim.deliveryId(),
                claim.version()
            );
        }
        requireClaimChange(changed);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void suppress(ClaimedEmail claim, String reason) {
        int changed;
        if ("UNKNOWN".equals(claim.previousStatus())) {
            changed = updateEligible(
                "update cf_notification_delivery set status='UNKNOWN',sent_at=null,next_attempt_at=null," +
                    "last_error=?,version=version+1,updated_at=now() where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
                reason,
                claim.deliveryId(),
                claim.version()
            );
        } else {
            changed = updateEligible(
                "update cf_notification_delivery set status='PERMANENT_FAILURE',sent_at=null,next_attempt_at=null," +
                    "last_error=?,version=version+1,updated_at=now() where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
                reason,
                claim.deliveryId(),
                claim.version()
            );
        }
        requireClaimChange(changed);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(ClaimedEmail claim, EmailSendResult result, String overrideError, long minimumRetryWindowMillis) {
        complete(claim, result, overrideError, minimumRetryWindowMillis, 0);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(
        ClaimedEmail claim,
        EmailSendResult result,
        String overrideError,
        long minimumRetryWindowMillis,
        long minimumRetryDelaySeconds
    ) {
        String error =
            overrideError != null
                ? overrideError
                : switch (result) {
                      case CONFIRMED -> null;
                      case RETRYABLE -> "GATEWAY_RETRYABLE";
                      case UNKNOWN -> "GATEWAY_RESULT_UNKNOWN";
                      case PERMANENT_FAILURE -> "GATEWAY_REJECTED";
                      case RECONCILIATION_REQUIRED -> "GATEWAY_RECONCILIATION_REQUIRED";
                  };
        long delaySeconds = Math.max(minimumRetryDelaySeconds, Math.min(3600, 1 << Math.min(11, Math.max(0, claim.attemptCount() - 1))));
        int changed = switch (result) {
            case CONFIRMED -> updateEligible(
                "update cf_notification_delivery set status='CONFIRMED',sent_at=now()," +
                    "next_attempt_at=null,last_error=null,version=version+1,updated_at=now() " +
                    "where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
                claim.deliveryId(),
                claim.version()
            );
            case PERMANENT_FAILURE -> completePermanent(claim, error);
            case RETRYABLE -> completeRetryable(claim, error, delaySeconds, minimumRetryWindowMillis);
            case UNKNOWN -> completeUnknown(claim, error, delaySeconds, minimumRetryWindowMillis);
            case RECONCILIATION_REQUIRED -> updateEligible(
                "update cf_notification_delivery set status='UNKNOWN',sent_at=null," +
                    "next_attempt_at=null,last_error=?,version=version+1,updated_at=now() " +
                    "where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
                error,
                claim.deliveryId(),
                claim.version()
            );
        };
        requireClaimChange(changed);
    }

    private int completePermanent(ClaimedEmail claim, String error) {
        if ("UNKNOWN".equals(claim.previousStatus())) {
            return updateEligible(
                "update cf_notification_delivery set status='UNKNOWN',sent_at=null,next_attempt_at=null," +
                    "last_error='GATEWAY_REJECTED_AFTER_UNKNOWN',version=version+1,updated_at=now() " +
                    "where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
                claim.deliveryId(),
                claim.version()
            );
        }
        return updateEligible(
            "update cf_notification_delivery set status='PERMANENT_FAILURE',sent_at=null,next_attempt_at=null," +
                "last_error=?,version=version+1,updated_at=now() where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
            error,
            claim.deliveryId(),
            claim.version()
        );
    }

    private int completeRetryable(ClaimedEmail claim, String error, long delaySeconds, long minimumRetryWindowMillis) {
        if ("UNKNOWN".equals(claim.previousStatus())) {
            return updateEligible(
                "update cf_notification_delivery set status='UNKNOWN',sent_at=null," +
                    "next_attempt_at=case when idempotency_expires_at>now()+((? * interval '1 second')+" +
                    "(? * interval '1 millisecond')) then now()+(? * interval '1 second') else null end," +
                    "last_error=case when idempotency_expires_at>now()+((? * interval '1 second')+" +
                    "(? * interval '1 millisecond')) then 'GATEWAY_RETRYABLE_AFTER_UNKNOWN' " +
                    "when idempotency_expires_at>now() then 'IDEMPOTENCY_WINDOW_TOO_SHORT' " +
                    "else 'IDEMPOTENCY_WINDOW_EXPIRED' end,version=version+1,updated_at=now() " +
                    "where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
                delaySeconds,
                minimumRetryWindowMillis,
                delaySeconds,
                delaySeconds,
                minimumRetryWindowMillis,
                claim.deliveryId(),
                claim.version()
            );
        }
        return updateEligible(
            "update cf_notification_delivery set status='RETRYABLE',sent_at=null," +
                "next_attempt_at=now()+(? * interval '1 second'),last_error=?,version=version+1,updated_at=now() " +
                "where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
            delaySeconds,
            error,
            claim.deliveryId(),
            claim.version()
        );
    }

    private int completeUnknown(ClaimedEmail claim, String error, long delaySeconds, long minimumRetryWindowMillis) {
        return updateEligible(
            "update cf_notification_delivery set status='UNKNOWN',sent_at=null," +
                "next_attempt_at=case when idempotency_expires_at>now()+((? * interval '1 second')+" +
                "(? * interval '1 millisecond')) then now()+(? * interval '1 second') else null end," +
                "last_error=case when idempotency_expires_at>now()+((? * interval '1 second')+" +
                "(? * interval '1 millisecond')) then ? when idempotency_expires_at>now() " +
                "then 'IDEMPOTENCY_WINDOW_TOO_SHORT' else 'IDEMPOTENCY_WINDOW_EXPIRED' end," +
                "version=version+1,updated_at=now() where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
            delaySeconds,
            minimumRetryWindowMillis,
            delaySeconds,
            delaySeconds,
            minimumRetryWindowMillis,
            error,
            claim.deliveryId(),
            claim.version()
        );
    }

    /** Apply the same immutable cohort guard to every state mutation, including expiry and stale claims. */
    private int updateEligible(String sql, Object... arguments) {
        return jdbc.update(sql + " and " + cohortPredicate("cf_notification_delivery"), cohortArguments(arguments));
    }

    private String cohortPredicate(String deliveryAlias) {
        if (sendNotBefore == null) return "true";
        // Both timestamps originate in database transaction defaults, never the event's occurred_at payload.
        // Follow the FK rather than matching a mutable/external event key. Unknown provenance fails closed.
        return (
            deliveryAlias +
            ".created_at>=? and exists(select 1 from cf_notification cohort_notification " +
            "join cf_outbox_event cohort_event on cohort_event.id=cohort_notification.outbox_event_id " +
            "where cohort_notification.id=" +
            deliveryAlias +
            ".notification_id and cohort_event.created_at>=?)"
        );
    }

    private Object[] cohortArguments(Object... arguments) {
        if (sendNotBefore == null) return arguments;
        List<Object> scoped = new ArrayList<>(Arrays.asList(arguments));
        scoped.add(Timestamp.from(sendNotBefore));
        scoped.add(Timestamp.from(sendNotBefore));
        return scoped.toArray();
    }

    private static void requireClaimChange(int changed) {
        if (changed != 1) throw new IllegalStateException("Email delivery claim was superseded before completion");
    }

    public record ClaimedEmail(
        long deliveryId,
        long notificationId,
        long recipientId,
        String deliveryKey,
        String previousStatus,
        int attemptCount,
        long version,
        String immutableEnvelope
    ) {}

    private record EnvelopeCandidate(ClaimedEmail email, String gatewayIdentity, boolean attempted, boolean enoughWindow) {}
}
