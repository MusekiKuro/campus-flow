package com.campusflow.notification;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Owns the short database transactions around email delivery claims and results. */
@Service
public class NotificationEmailDeliveryState {

    private static final long CLAIM_LEASE_SECONDS = 30;
    private final JdbcTemplate jdbc;

    public NotificationEmailDeliveryState(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void expireAmbiguousDeliveries(long minimumRetryWindowMillis) {
        jdbc.update("update cf_notification_delivery set next_attempt_at=null,last_error=case " +
                "when idempotency_expires_at is null or idempotency_expires_at<=now() then 'IDEMPOTENCY_WINDOW_EXPIRED' " +
                "else 'IDEMPOTENCY_WINDOW_TOO_SHORT' end,version=version+1,updated_at=now() " +
                "where channel='EMAIL' and status='UNKNOWN' and next_attempt_at<=now() and " +
                "(idempotency_expires_at is null or idempotency_expires_at<=now()+(? * interval '1 millisecond'))",
            minimumRetryWindowMillis);
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public List<Long> dueIds(int limit, long minimumRetryWindowMillis) {
        return jdbc.queryForList("select id from cf_notification_delivery where channel='EMAIL' and " +
            "status in ('PENDING','RETRYABLE','UNKNOWN') and next_attempt_at<=now() and email_message_json is not null and " +
            "(status<>'UNKNOWN' or (idempotency_expires_at is not null and " +
            "idempotency_expires_at>now()+(? * interval '1 millisecond'))) " +
            "order by next_attempt_at,id limit ?", Long.class, minimumRetryWindowMillis, limit);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<ClaimedEmail> claim(long deliveryId, long gatewayWindowMillis, long minimumRetryWindowMillis) {
        List<ClaimedEmail> candidates = jdbc.query("select d.id,d.notification_id,n.recipient_id,d.delivery_key,d.status," +
                "d.attempt_count,d.version,d.email_message_json::text as email_message_json from cf_notification_delivery d " +
                "join cf_notification n on n.id=d.notification_id where d.id=? and d.channel='EMAIL' " +
                "and d.status in ('PENDING','RETRYABLE','UNKNOWN') and d.next_attempt_at<=now() " +
                "and d.email_message_json is not null and (d.status<>'UNKNOWN' or " +
                "(d.idempotency_expires_at is not null and " +
                "d.idempotency_expires_at>now()+(? * interval '1 millisecond'))) for update of d skip locked",
            (rs, row) -> new ClaimedEmail(rs.getLong("id"), rs.getLong("notification_id"), rs.getLong("recipient_id"),
                rs.getString("delivery_key"), rs.getString("status"), rs.getInt("attempt_count"), rs.getLong("version"),
                rs.getString("email_message_json")), deliveryId, minimumRetryWindowMillis);
        if (candidates.isEmpty()) return Optional.empty();

        ClaimedEmail candidate = candidates.get(0);
        int updated = jdbc.update("update cf_notification_delivery set status='UNKNOWN',attempt_count=attempt_count+1," +
                "first_attempt_at=coalesce(first_attempt_at,now())," +
                "idempotency_expires_at=coalesce(idempotency_expires_at,now()+(? * interval '1 millisecond'))," +
                "next_attempt_at=now()+(? * interval '1 second'),last_error='EMAIL_ATTEMPT_CLAIMED'," +
                "version=version+1,updated_at=now() " +
                "where id=? and version=? and channel='EMAIL' and status in ('PENDING','RETRYABLE','UNKNOWN')",
            gatewayWindowMillis, CLAIM_LEASE_SECONDS, candidate.deliveryId(), candidate.version());
        if (updated != 1) return Optional.empty();

        return Optional.of(new ClaimedEmail(candidate.deliveryId(), candidate.notificationId(), candidate.recipientId(),
            candidate.deliveryKey(), candidate.previousStatus(), candidate.attemptCount() + 1, candidate.version() + 1,
            candidate.immutableEnvelope()));
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public boolean hasSufficientUnknownWindow(ClaimedEmail claim, long minimumRetryWindowMillis) {
        Boolean available = jdbc.queryForObject("select exists(select 1 from cf_notification_delivery where id=? and " +
            "channel='EMAIL' and status='UNKNOWN' and version=? and idempotency_expires_at>now()+(? * interval '1 millisecond'))",
            Boolean.class, claim.deliveryId(), claim.version(), minimumRetryWindowMillis);
        return Boolean.TRUE.equals(available);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void stopUnknownForInsufficientWindow(ClaimedEmail claim) {
        int changed = jdbc.update("update cf_notification_delivery set next_attempt_at=null,last_error=case " +
                "when idempotency_expires_at>now() then 'IDEMPOTENCY_WINDOW_TOO_SHORT' " +
                "else 'IDEMPOTENCY_WINDOW_EXPIRED' end,version=version+1,updated_at=now() " +
                "where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
            claim.deliveryId(), claim.version());
        requireClaimChange(changed);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void deferWithoutNetwork(ClaimedEmail claim, String error, long minimumRetryWindowMillis) {
        int delaySeconds = Math.min(3600, 1 << Math.min(11, Math.max(0, claim.attemptCount() - 1)));
        int changed;
        if ("UNKNOWN".equals(claim.previousStatus())) {
            changed = jdbc.update("update cf_notification_delivery set status='UNKNOWN',sent_at=null," +
                    "next_attempt_at=case when idempotency_expires_at>now()+((? * interval '1 second')+" +
                    "(? * interval '1 millisecond')) then now()+(? * interval '1 second') else null end," +
                    "last_error=case when idempotency_expires_at>now()+((? * interval '1 second')+" +
                    "(? * interval '1 millisecond')) then ? when idempotency_expires_at>now() " +
                    "then 'IDEMPOTENCY_WINDOW_TOO_SHORT' else 'IDEMPOTENCY_WINDOW_EXPIRED' end," +
                    "version=version+1,updated_at=now() where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
                delaySeconds, minimumRetryWindowMillis, delaySeconds, delaySeconds, minimumRetryWindowMillis,
                error, claim.deliveryId(), claim.version());
        } else {
            changed = jdbc.update("update cf_notification_delivery set status='RETRYABLE',sent_at=null," +
                    "next_attempt_at=now()+(? * interval '1 second'),last_error=?,version=version+1,updated_at=now() " +
                    "where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
                delaySeconds, error, claim.deliveryId(), claim.version());
        }
        requireClaimChange(changed);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void suppress(ClaimedEmail claim, String reason) {
        int changed;
        if ("UNKNOWN".equals(claim.previousStatus())) {
            changed = jdbc.update("update cf_notification_delivery set status='UNKNOWN',sent_at=null,next_attempt_at=null," +
                    "last_error=?,version=version+1,updated_at=now() where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
                reason, claim.deliveryId(), claim.version());
        } else {
            changed = jdbc.update("update cf_notification_delivery set status='PERMANENT_FAILURE',sent_at=null,next_attempt_at=null," +
                    "last_error=?,version=version+1,updated_at=now() where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
                reason, claim.deliveryId(), claim.version());
        }
        requireClaimChange(changed);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(ClaimedEmail claim, EmailSendResult result, String overrideError, long minimumRetryWindowMillis) {
        String error = overrideError != null ? overrideError : switch (result) {
            case CONFIRMED -> null;
            case RETRYABLE -> "GATEWAY_RETRYABLE";
            case UNKNOWN -> "GATEWAY_RESULT_UNKNOWN";
            case PERMANENT_FAILURE -> "GATEWAY_REJECTED";
        };
        int delaySeconds = Math.min(3600, 1 << Math.min(11, Math.max(0, claim.attemptCount() - 1)));
        int changed = switch (result) {
            case CONFIRMED -> jdbc.update("update cf_notification_delivery set status='CONFIRMED',sent_at=now()," +
                    "next_attempt_at=null,last_error=null,version=version+1,updated_at=now() " +
                    "where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
                claim.deliveryId(), claim.version());
            case PERMANENT_FAILURE -> completePermanent(claim, error);
            case RETRYABLE -> completeRetryable(claim, error, delaySeconds, minimumRetryWindowMillis);
            case UNKNOWN -> completeUnknown(claim, error, delaySeconds, minimumRetryWindowMillis);
        };
        requireClaimChange(changed);
    }

    private int completePermanent(ClaimedEmail claim, String error) {
        if ("UNKNOWN".equals(claim.previousStatus())) {
            return jdbc.update("update cf_notification_delivery set status='UNKNOWN',sent_at=null,next_attempt_at=null," +
                    "last_error='GATEWAY_REJECTED_AFTER_UNKNOWN',version=version+1,updated_at=now() " +
                    "where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
                claim.deliveryId(), claim.version());
        }
        return jdbc.update("update cf_notification_delivery set status='PERMANENT_FAILURE',sent_at=null,next_attempt_at=null," +
                "last_error=?,version=version+1,updated_at=now() where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
            error, claim.deliveryId(), claim.version());
    }

    private int completeRetryable(ClaimedEmail claim, String error, int delaySeconds, long minimumRetryWindowMillis) {
        if ("UNKNOWN".equals(claim.previousStatus())) {
            return jdbc.update("update cf_notification_delivery set status='UNKNOWN',sent_at=null," +
                    "next_attempt_at=case when idempotency_expires_at>now()+((? * interval '1 second')+" +
                    "(? * interval '1 millisecond')) then now()+(? * interval '1 second') else null end," +
                    "last_error=case when idempotency_expires_at>now()+((? * interval '1 second')+" +
                    "(? * interval '1 millisecond')) then 'GATEWAY_RETRYABLE_AFTER_UNKNOWN' " +
                    "when idempotency_expires_at>now() then 'IDEMPOTENCY_WINDOW_TOO_SHORT' " +
                    "else 'IDEMPOTENCY_WINDOW_EXPIRED' end,version=version+1,updated_at=now() " +
                    "where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
                delaySeconds, minimumRetryWindowMillis, delaySeconds, delaySeconds, minimumRetryWindowMillis,
                claim.deliveryId(), claim.version());
        }
        return jdbc.update("update cf_notification_delivery set status='RETRYABLE',sent_at=null," +
                "next_attempt_at=now()+(? * interval '1 second'),last_error=?,version=version+1,updated_at=now() " +
                "where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
            delaySeconds, error, claim.deliveryId(), claim.version());
    }

    private int completeUnknown(ClaimedEmail claim, String error, int delaySeconds, long minimumRetryWindowMillis) {
        return jdbc.update("update cf_notification_delivery set status='UNKNOWN',sent_at=null," +
                "next_attempt_at=case when idempotency_expires_at>now()+((? * interval '1 second')+" +
                "(? * interval '1 millisecond')) then now()+(? * interval '1 second') else null end," +
                "last_error=case when idempotency_expires_at>now()+((? * interval '1 second')+" +
                "(? * interval '1 millisecond')) then ? when idempotency_expires_at>now() " +
                "then 'IDEMPOTENCY_WINDOW_TOO_SHORT' else 'IDEMPOTENCY_WINDOW_EXPIRED' end," +
                "version=version+1,updated_at=now() where id=? and version=? and channel='EMAIL' and status='UNKNOWN'",
            delaySeconds, minimumRetryWindowMillis, delaySeconds, delaySeconds, minimumRetryWindowMillis, error,
            claim.deliveryId(), claim.version());
    }

    private static void requireClaimChange(int changed) {
        if (changed != 1) throw new IllegalStateException("Email delivery claim was superseded before completion");
    }

    public record ClaimedEmail(long deliveryId, long notificationId, long recipientId, String deliveryKey,
                               String previousStatus, int attemptCount, long version, String immutableEnvelope) {}
}
