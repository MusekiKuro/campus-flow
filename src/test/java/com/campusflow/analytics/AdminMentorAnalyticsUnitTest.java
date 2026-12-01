package com.campusflow.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import com.campusflow.analytics.AdminMentorAnalyticsService.EvaluationAggregate;
import com.campusflow.analytics.AdminMentorAnalyticsService.HistoryEvent;
import com.campusflow.analytics.AdminMentorAnalyticsService.Reaction;
import com.campusflow.analytics.AdminMentorAnalyticsService.ReactionKind;
import com.campusflow.domain.enumeration.ProjectEventType;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class AdminMentorAnalyticsUnitTest {

    private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");

    private static HistoryEvent event(long project, ProjectEventType type, long actor, Duration offset) {
        return new HistoryEvent(project, type, actor, T0.plus(offset));
    }

    @Test
    void pairsSubmissionsWithTheDecidingMentor() {
        List<Reaction> reactions = AdminMentorAnalyticsService.reactions(
            List.of(
                event(1, ProjectEventType.SUBMITTED, 10, Duration.ZERO),
                event(1, ProjectEventType.APPROVED, 77, Duration.ofHours(5)),
                event(1, ProjectEventType.FINAL_SUBMITTED, 10, Duration.ofHours(10)),
                event(1, ProjectEventType.RETURNED, 77, Duration.ofHours(12)),
                event(1, ProjectEventType.FINAL_SUBMITTED, 10, Duration.ofHours(20)),
                event(1, ProjectEventType.COMPLETED, 77, Duration.ofHours(21))
            )
        );
        assertThat(reactions).containsExactly(
            new Reaction(ReactionKind.INITIAL, 77, Duration.ofHours(5).toMillis()),
            new Reaction(ReactionKind.FINAL, 77, Duration.ofHours(2).toMillis()),
            new Reaction(ReactionKind.FINAL, 77, Duration.ofHours(1).toMillis())
        );
    }

    @Test
    void ignoresWithdrawnUnansweredAndOrphanDecisions() {
        List<Reaction> reactions = AdminMentorAnalyticsService.reactions(
            List.of(
                event(1, ProjectEventType.SUBMITTED, 10, Duration.ZERO),
                event(1, ProjectEventType.WITHDRAWN, 10, Duration.ofHours(1)),
                event(1, ProjectEventType.APPROVED, 77, Duration.ofHours(2)),
                event(2, ProjectEventType.SUBMITTED, 10, Duration.ZERO),
                event(3, ProjectEventType.REJECTED, 77, Duration.ofHours(3))
            )
        );
        assertThat(reactions).isEmpty();
    }

    @Test
    void doesNotLeakPendingSubmissionAcrossProjects() {
        List<Reaction> reactions = AdminMentorAnalyticsService.reactions(
            List.of(event(1, ProjectEventType.SUBMITTED, 10, Duration.ZERO), event(2, ProjectEventType.APPROVED, 77, Duration.ofHours(4)))
        );
        assertThat(reactions).isEmpty();
    }

    @Test
    void resubmissionRestartsTheClock() {
        List<Reaction> reactions = AdminMentorAnalyticsService.reactions(
            List.of(
                event(1, ProjectEventType.SUBMITTED, 10, Duration.ZERO),
                event(1, ProjectEventType.REJECTED, 77, Duration.ofHours(3)),
                event(1, ProjectEventType.SUBMITTED, 10, Duration.ofHours(30)),
                event(1, ProjectEventType.APPROVED, 78, Duration.ofHours(32))
            )
        );
        assertThat(reactions).containsExactly(
            new Reaction(ReactionKind.INITIAL, 77, Duration.ofHours(3).toMillis()),
            new Reaction(ReactionKind.INITIAL, 78, Duration.ofHours(2).toMillis())
        );
    }

    @Test
    void medianAndAverageUseHours() {
        var odd = AdminMentorAnalyticsService.reactionTime(
            List.of(Duration.ofHours(1).toMillis(), Duration.ofHours(2).toMillis(), Duration.ofHours(9).toMillis())
        );
        assertThat(odd.sampleCount()).isEqualTo(3);
        assertThat(odd.medianHours()).isEqualTo(2.0);
        assertThat(odd.averageHours()).isEqualTo(4.0);

        var even = AdminMentorAnalyticsService.reactionTime(List.of(Duration.ofHours(1).toMillis(), Duration.ofHours(4).toMillis()));
        assertThat(even.medianHours()).isEqualTo(2.5);
        assertThat(even.averageHours()).isEqualTo(2.5);
    }

    @Test
    void emptyReactionSampleHasNoAverages() {
        var none = AdminMentorAnalyticsService.reactionTime(null);
        assertThat(none.sampleCount()).isZero();
        assertThat(none.medianHours()).isNull();
        assertThat(none.averageHours()).isNull();
    }

    @Test
    void calibrationConvertsRubricAveragesToPercentsAndFlagsSmallSamples() {
        var small = AdminMentorAnalyticsService.calibration(new EvaluationAggregate(2, 80, 15, 24, 10, 20, 7.5));
        assertThat(small.sufficientSample()).isFalse();
        assertThat(small.averageTotalScore()).isEqualTo(80.0);
        assertThat(small.ideaPercent()).isEqualTo(100.0);
        assertThat(small.implementationPercent()).isEqualTo(80.0);
        assertThat(small.taskPercent()).isEqualTo(50.0);
        assertThat(small.technicalPercent()).isEqualTo(100.0);
        assertThat(small.presentationPercent()).isEqualTo(50.0);

        assertThat(AdminMentorAnalyticsService.calibration(new EvaluationAggregate(3, 60, 10, 20, 10, 10, 10)).sufficientSample()).isTrue();
    }

    @Test
    void noEvaluationsMeansNoAverages() {
        var none = AdminMentorAnalyticsService.calibration(null);
        assertThat(none.evaluatedCount()).isZero();
        assertThat(none.sufficientSample()).isFalse();
        assertThat(none.averageTotalScore()).isNull();
    }
}
