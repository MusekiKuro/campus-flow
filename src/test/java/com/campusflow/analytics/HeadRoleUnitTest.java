package com.campusflow.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.campusflow.access.Actor;
import com.campusflow.access.GlobalRoleResolver;
import com.campusflow.domain.Authority;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.repository.UserRepository;
import com.campusflow.shared.ApiException;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** HEAD-01 pure rules: role resolution, the department-viewer predicate and whose mentor analytics a request is about. */
class HeadRoleUnitTest {

    private static Authority authority(String name) {
        Authority authority = new Authority();
        authority.setName(name);
        return authority;
    }

    private static Actor actor(long id, GlobalRole role) {
        return new Actor(id, role, UUID.randomUUID());
    }

    @Test
    void resolvesHeadAuthorityToHeadRoleBelowAdmin() {
        GlobalRoleResolver resolver = new GlobalRoleResolver(mock(UserRepository.class));
        assertThat(resolver.fromAuthorities(Set.of(authority("ROLE_HEAD")))).isEqualTo(GlobalRole.HEAD);
        assertThat(resolver.fromAuthorities(Set.of(authority("ROLE_HEAD"), authority("ROLE_USER")))).isEqualTo(GlobalRole.HEAD);
        assertThat(resolver.fromAuthorities(Set.of(authority("ROLE_HEAD"), authority("ROLE_ADMIN")))).isEqualTo(GlobalRole.ADMIN);
    }

    @Test
    void onlyAdminAndHeadAreDepartmentViewers() {
        assertThat(GlobalRole.ADMIN.isDepartmentViewer()).isTrue();
        assertThat(GlobalRole.HEAD.isDepartmentViewer()).isTrue();
        assertThat(GlobalRole.MENTOR.isDepartmentViewer()).isFalse();
        assertThat(GlobalRole.STUDENT.isDepartmentViewer()).isFalse();
    }

    @Test
    void mentorAnalyticsSubjectRules() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(any(String.class), eq(Boolean.class), eq(7L))).thenReturn(true);
        when(jdbc.queryForObject(any(String.class), eq(Boolean.class), eq(8L))).thenReturn(false);

        assertThat(MentorAnalyticsSubject.resolve(jdbc, actor(5, GlobalRole.MENTOR), null)).isEqualTo(5L);
        assertThat(MentorAnalyticsSubject.resolve(jdbc, actor(5, GlobalRole.MENTOR), 5L)).isEqualTo(5L);
        assertThatThrownBy(() -> MentorAnalyticsSubject.resolve(jdbc, actor(5, GlobalRole.MENTOR), 7L)).isInstanceOf(ApiException.class);

        assertThat(MentorAnalyticsSubject.resolve(jdbc, actor(1, GlobalRole.HEAD), 7L)).isEqualTo(7L);
        assertThatThrownBy(() -> MentorAnalyticsSubject.resolve(jdbc, actor(1, GlobalRole.HEAD), null)).isInstanceOfSatisfying(
            ApiException.class,
            e -> assertThat(e.status().value()).isEqualTo(400)
        );
        assertThatThrownBy(() -> MentorAnalyticsSubject.resolve(jdbc, actor(1, GlobalRole.HEAD), 8L)).isInstanceOfSatisfying(
            ApiException.class,
            e -> assertThat(e.status().value()).isEqualTo(404)
        );

        for (GlobalRole role : new GlobalRole[] { GlobalRole.ADMIN, GlobalRole.STUDENT }) {
            assertThatThrownBy(() -> MentorAnalyticsSubject.resolve(jdbc, actor(2, role), 7L)).isInstanceOfSatisfying(
                ApiException.class,
                e -> assertThat(e.status().value()).isEqualTo(403)
            );
        }
    }
}
