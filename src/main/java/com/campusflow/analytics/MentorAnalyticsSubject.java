package com.campusflow.analytics;

import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.shared.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Whose data a mentor-analytics request is about. A mentor always sees their own; the read-only head of department
 * must pick an existing mentor explicitly. Everyone else is forbidden.
 */
final class MentorAnalyticsSubject {

    private MentorAnalyticsSubject() {}

    static long resolve(JdbcTemplate jdbc, Actor actor, Long mentorId) {
        if (actor.role() == GlobalRole.MENTOR) {
            if (mentorId != null && mentorId != actor.userId()) throw ApiException.forbidden();
            return actor.userId();
        }
        if (actor.role() != GlobalRole.HEAD) throw ApiException.forbidden();
        if (mentorId == null || mentorId <= 0) throw new ApiException(HttpStatus.BAD_REQUEST, "request.invalid");
        Boolean mentor = jdbc.queryForObject("select cf_is_mentor(?)", Boolean.class, mentorId);
        if (!Boolean.TRUE.equals(mentor)) throw ApiException.notFound();
        return mentorId;
    }
}
