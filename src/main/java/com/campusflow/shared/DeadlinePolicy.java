package com.campusflow.shared;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;
import org.springframework.stereotype.Component;

/** Calendar deadlines use the exclusive start of the following Almaty day. */
@Component
public class DeadlinePolicy {

    public static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");

    public Instant endExclusive(LocalDate date) {
        return Objects.requireNonNull(date).plusDays(1).atStartOfDay(ALMATY).toInstant();
    }

    public Instant reminderAt(LocalDate date) {
        return endExclusive(date).minus(Duration.ofHours(24));
    }

    public boolean isOverdue(LocalDate date, Instant now) {
        return !Objects.requireNonNull(now).isBefore(endExclusive(date));
    }
}
