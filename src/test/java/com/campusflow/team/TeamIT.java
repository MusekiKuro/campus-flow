package com.campusflow.team;

import static org.assertj.core.api.Assertions.*;

import com.campusflow.IntegrationTest;
import com.campusflow.access.Actor;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.shared.ApiException;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@IntegrationTest
class TeamIT {
    @Autowired TeamService teams;
    @Autowired MembershipRequestService requests;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired ObjectMapper json;
    @Autowired ProjectAccessPolicy projects;

    @Test
    void createsExactlyOneLeaderAndRolesStayWithinEachTeam() {
        long first = tx.execute(s -> TeamTestSupport.student(jdbc, "First", "Leader", "en"));
        long second = tx.execute(s -> TeamTestSupport.student(jdbc, "Second", "Leader", "en"));
        TeamDTO a = teams.create(TeamTestSupport.actor(first), new TeamDraft("Alpha", "Alpha description"));
        TeamDTO b = teams.create(TeamTestSupport.actor(second), new TeamDraft("Beta", "Beta description"));
        assertThat(jdbc.queryForObject("select count(*) from cf_team_member where team_id=? and role='LEADER' and left_at is null", Integer.class, a.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from cf_team_member where team_id=? and role='LEADER' and left_at is null", Integer.class, b.id())).isEqualTo(1);
        assertThat(a.leaderId()).isEqualTo(first);
        assertThat(b.leaderId()).isEqualTo(second);
        assertThat(jdbc.queryForMap("select created_by_user_id,updated_by_user_id from cf_team where id=?", a.id()))
            .containsEntry("created_by_user_id", first).containsEntry("updated_by_user_id", first);
        assertThat(jdbc.queryForMap("select created_by_user_id,updated_by_user_id from cf_team where id=?", b.id()))
            .containsEntry("created_by_user_id", second).containsEntry("updated_by_user_id", second);
        assertThat(a.version()).isEqualTo(jdbc.queryForObject("select version from cf_team where id=?", Long.class, a.id()));
        assertThatThrownBy(() -> teams.get(TeamTestSupport.actor(first), b.id())).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(404));
        assertThatThrownBy(() -> teams.update(TeamTestSupport.actor(first), b.id(), new TeamUpdateRequest("Hijacked", "Text", b.version()))).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(404));
    }

    @Test
    void catalogUsesExactSafeShapeAndSearchesOnlyTeamName() throws Exception {
        long leader = tx.execute(s -> TeamTestSupport.student(jdbc, "Catalog", "Leader", "ru"));
        TeamDTO team = teams.create(TeamTestSupport.actor(leader), new TeamDraft("Visible Club", "secret-description"));
        var page = teams.catalog(TeamTestSupport.actor(leader), 0, 20, "visible");
        assertThat(page.totalElements()).isGreaterThanOrEqualTo(1);
        TeamCardDTO card = page.content().stream().filter(c -> c.teamId().equals(team.id())).findFirst().orElseThrow();
        assertThat(json.readTree(json.writeValueAsString(card)).properties().stream().map(java.util.Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()))
            .isEqualTo(Set.of("teamId", "name", "memberNames", "memberCount", "categoryNames", "mentorNames", "teamActivity"));
        assertThat(card.memberNames()).containsExactly("Catalog Leader");
        assertThat(card.teamActivity()).isEqualTo(TeamActivity.ACTIVE);
        assertThat(teams.catalog(TeamTestSupport.actor(leader), 0, 20, "secret-description").content())
            .noneMatch(c -> c.teamId().equals(team.id()));
    }

    @Test
    void catalogLocalizesDistinctAggregatesAndNeverSearchesPrivateProjectText() {
        long leader = tx.execute(s -> TeamTestSupport.student(jdbc, "Lucia", "North", "ru"));
        long mentor = tx.execute(s -> TeamTestSupport.user(jdbc, "Ada", "Mentor", "en", "ROLE_MENTOR", true));
        TeamDTO team = teams.create(TeamTestSupport.actor(leader), new TeamDraft("Public Group", "private team description"));
        long category = tx.execute(s -> jdbc.queryForObject(
            "insert into cf_category(name_kk,name_ru,name_en,active) values (?,?,?,false) returning id", Long.class,
            "Қазақша", "Физика", "Physics"));
        tx.executeWithoutResult(s -> {
            for (int i = 0; i < 2; i++) jdbc.update(
                "insert into cf_project(team_id,category_id,mentor_id,title,description,status,start_date,deadline,submission_number,problem_flag) " +
                    "values (?,?,?,'PrivateResearch','HiddenNeedle','COMPLETED',current_date,current_date+10,0,false)",
                team.id(), category, mentor);
        });
        TeamCardDTO card = teams.catalog(TeamTestSupport.actor(leader), 0, 20, "физика").content().stream()
            .filter(c -> c.teamId().equals(team.id())).findFirst().orElseThrow();
        assertThat(card.categoryNames()).containsExactly("Физика");
        assertThat(card.mentorNames()).containsExactly("Ada Mentor");
        assertThat(card.teamActivity()).isEqualTo(TeamActivity.COMPLETED);
        assertThat(teams.catalog(TeamTestSupport.actor(leader), 0, 20, "Physics").content())
            .anyMatch(c -> c.teamId().equals(team.id()));
        assertThat(teams.catalog(TeamTestSupport.actor(leader), 0, 20, "Lucia").content())
            .anyMatch(c -> c.teamId().equals(team.id()));
        assertThat(teams.catalog(TeamTestSupport.actor(leader), 0, 20, "Ada Mentor").content())
            .anyMatch(c -> c.teamId().equals(team.id()));
        for (String hidden : new String[] {"PrivateResearch", "HiddenNeedle", "private team description"})
            assertThat(teams.catalog(TeamTestSupport.actor(leader), 0, 20, hidden).content())
                .noneMatch(c -> c.teamId().equals(team.id()));
        tx.executeWithoutResult(s -> jdbc.update(
            "insert into cf_project(team_id,category_id,title,description,status,start_date,deadline,submission_number,problem_flag) " +
                "values (?,?,'Draft','Description','DRAFT',current_date,current_date+10,0,false)", team.id(), category));
        assertThat(teams.catalog(TeamTestSupport.actor(leader), 0, 20, "Public Group").content().stream()
            .filter(c -> c.teamId().equals(team.id())).findFirst().orElseThrow().teamActivity()).isEqualTo(TeamActivity.ACTIVE);
    }

    @Test
    void detailAndRosterUseCurrentScopeAndVersion() {
        long leader = tx.execute(s -> TeamTestSupport.student(jdbc, "Scope", "Leader", "en"));
        long stranger = tx.execute(s -> TeamTestSupport.student(jdbc, "Scope", "Stranger", "en"));
        long mentor = tx.execute(s -> TeamTestSupport.user(jdbc, "Scope", "Mentor", "en", "ROLE_MENTOR", true));
        long admin = tx.execute(s -> TeamTestSupport.user(jdbc, "Scope", "Admin", "en", "ROLE_ADMIN", true));
        TeamDTO team = teams.create(TeamTestSupport.actor(leader), new TeamDraft("Scoped Group", "Description"));
        assertThatThrownBy(() -> teams.get(TeamTestSupport.actor(stranger), team.id()))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(404));
        assertThatThrownBy(() -> teams.members(TeamTestSupport.actor(stranger), team.id()))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(404));
        assertThat(teams.get(TeamTestSupport.actor(admin, GlobalRole.ADMIN), team.id()).id()).isEqualTo(team.id());
        long category = tx.execute(s -> jdbc.queryForObject(
            "insert into cf_category(name_kk,name_ru,name_en,active) values ('A','B','C',true) returning id", Long.class));
        tx.executeWithoutResult(s -> jdbc.update(
            "insert into cf_project(team_id,category_id,mentor_id,title,description,status,start_date,deadline,submission_number,problem_flag) " +
                "values (?,?,?,'Work','Description','DRAFT',current_date,current_date+10,0,false)", team.id(), category, mentor));
        assertThat(teams.get(TeamTestSupport.actor(mentor, GlobalRole.MENTOR), team.id()).id()).isEqualTo(team.id());
        assertThat(teams.members(TeamTestSupport.actor(mentor, GlobalRole.MENTOR), team.id())).hasSize(1);
        assertThatThrownBy(() -> teams.update(TeamTestSupport.actor(leader), team.id(),
            new TeamUpdateRequest("Changed", "Text", team.version()+1)))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
        TeamDTO changed = teams.update(TeamTestSupport.actor(leader), team.id(), new TeamUpdateRequest("Changed", "Text", team.version()));
        assertThat(changed.version()).isEqualTo(team.version()+1);
        assertThat(teams.members(TeamTestSupport.actor(leader), team.id()).getFirst().user().id()).isEqualTo(leader);
    }

    @Test
    void catalogPaginatesWithStableIdsHidesClosedTeamsAndCountsBlockedCurrentMembers() {
        String prefix = "Page" + java.util.UUID.randomUUID().toString().replace("-", "");
        long leader = tx.execute(s -> TeamTestSupport.student(jdbc, "Page", "Leader", "en"));
        long member = tx.execute(s -> TeamTestSupport.student(jdbc, "Page", "Member", "en"));
        TeamDTO first = teams.create(TeamTestSupport.actor(leader), new TeamDraft(prefix + " A", "Description"));
        TeamDTO second = teams.create(TeamTestSupport.actor(leader), new TeamDraft(prefix + " B", "Description"));
        TeamDTO third = teams.create(TeamTestSupport.actor(leader), new TeamDraft(prefix + " C", "Description"));
        tx.executeWithoutResult(s -> jdbc.update(
            "insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'MEMBER',now())", first.id(), member));
        tx.executeWithoutResult(s -> jdbc.update("update jhi_user set activated=false where id=?", member));
        var p0 = teams.catalog(TeamTestSupport.actor(leader), 0, 1, prefix);
        var p1 = teams.catalog(TeamTestSupport.actor(leader), 1, 1, prefix);
        assertThat(p0.totalElements()).isEqualTo(3);
        assertThat(p0.totalPages()).isEqualTo(3);
        assertThat(p0.content()).extracting(TeamCardDTO::teamId).containsExactly(first.id());
        assertThat(p1.content()).extracting(TeamCardDTO::teamId).containsExactly(second.id());
        assertThat(p0.content().getFirst().memberCount()).isEqualTo(2);
        assertThat(p0.content().getFirst().memberNames()).containsExactly("Page Leader", "Page Member");
        tx.executeWithoutResult(s -> {
            jdbc.update("update cf_team_member set left_at=now(),left_by_user_id=? where team_id=? and left_at is null",
                leader, third.id());
            jdbc.update("update cf_team set closed_at=now(),closed_by_user_id=?,closure_reason='Test' where id=?", leader, third.id());
        });
        assertThat(teams.catalog(TeamTestSupport.actor(leader), 0, 20, prefix).totalElements()).isEqualTo(2);
        assertThat(teams.catalog(TeamTestSupport.actor(leader), 0, 20, prefix + "%").content()).isEmpty();
    }

    @Test
    void currentMemberHasVisibleButForbiddenLeaderMutationsWhileOutsiderIsHidden() {
        long leader = tx.execute(s -> TeamTestSupport.student(jdbc, "Rights", "Leader", "en"));
        long member = tx.execute(s -> TeamTestSupport.student(jdbc, "Rights", "Member", "en"));
        long outsider = tx.execute(s -> TeamTestSupport.student(jdbc, "Rights", "Outsider", "en"));
        TeamDTO team = teams.create(TeamTestSupport.actor(leader), new TeamDraft("Rights Team", "Description"));
        var invitation = requests.invite(TeamTestSupport.actor(leader), team.id(), member);
        requests.decide(TeamTestSupport.actor(member), invitation.id(), RequestDecision.ACCEPT, invitation.version());
        assertThatThrownBy(() -> teams.update(TeamTestSupport.actor(member), team.id(),
            new TeamUpdateRequest("Not Leader", "Description", team.version())))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(403));
        assertThatThrownBy(() -> requests.invite(TeamTestSupport.actor(member), team.id(), outsider))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(403));
        assertThatThrownBy(() -> teams.update(TeamTestSupport.actor(outsider), team.id(),
            new TeamUpdateRequest("Not Member", "Description", team.version())))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(404));
        assertThatThrownBy(() -> requests.invite(TeamTestSupport.actor(outsider), team.id(), member))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(404));
    }
}
