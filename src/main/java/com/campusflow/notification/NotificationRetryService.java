package com.campusflow.notification;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationRetryService {

    private final JdbcTemplate jdbc;

    public NotificationRetryService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(long outboxId) {
        Integer retries = jdbc.queryForObject("select retry_count from cf_outbox_event where id=? and published_at is null",
            Integer.class, outboxId);
        if (retries == null) return;
        int delaySeconds = Math.min(3600, 1 << Math.min(11, retries));
        jdbc.update("update cf_outbox_event set retry_count=retry_count+1,available_at=now()+(? * interval '1 second')," +
            "updated_at=now() where id=? and published_at is null", delaySeconds, outboxId);
    }
}
