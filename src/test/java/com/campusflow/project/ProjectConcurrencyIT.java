package com.campusflow.project;

import static org.assertj.core.api.Assertions.*;

import com.campusflow.IntegrationTest;
import com.campusflow.account.CategoryAdministrationService;
import com.campusflow.account.UserAdministrationService;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.repository.UserRepository;
import com.campusflow.shared.ApiException;
import java.lang.reflect.InvocationTargetException;
import java.time.LocalDate;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.TestPropertySource;

@IntegrationTest
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=4")
class ProjectConcurrencyIT {
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired ProjectService projects;
    @Autowired CategoryAdministrationService categories;
    @Autowired InitialReviewService review;
    @Autowired ProjectMembershipService members;
    @Autowired UserAdministrationService administration;
    @Autowired UserRepository users;

    @Test
    void submitSerializesWithLateUpdateAndMemberAddition() throws Exception {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long member = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        tx.executeWithoutResult(s -> ProjectTestSupport.teamMember(jdbc, team, member));
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var l = ProjectTestSupport.actor(leader, GlobalRole.STUDENT);
        var first = projects.create(l, draft(team, category));
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch submitted = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> submit = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-submit'");
                review.transition(l, first.id(), InitialAction.SUBMIT, first.version(), null);
                submitted.countDown(); await(release);
            }));
            assertThat(submitted.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> lateUpdate = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-late-update'");
                projects.update(l, first.id(), new ProjectUpdateRequest("Late", "Description", category,
                    LocalDate.of(2026,10,1), LocalDate.of(2026,11,1), first.version()));
            }));
            awaitBlocked("cf05-late-update", lateUpdate);
            release.countDown(); submit.get(10, TimeUnit.SECONDS);
            assertThatThrownBy(() -> lateUpdate.get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(ApiException.class);
        }
        assertThat(projects.get(l, first.id()).status()).isEqualTo(com.campusflow.domain.enumeration.ProjectStatus.SUBMITTED);
        assertThat(projects.get(l, first.id()).title()).isEqualTo("Concurrent");
        assertThat(jdbc.queryForObject("select count(*) from cf_project_history where project_id=?", Integer.class, first.id())).isEqualTo(2);

        var second = projects.create(l, draft(team, category));
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch submitted = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> submit = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-submit-member'");
                review.transition(l, second.id(), InitialAction.SUBMIT, second.version(), null);
                submitted.countDown(); await(release);
            }));
            assertThat(submitted.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> lateAdd = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-late-add'");
                members.addMember(l, second.id(), member, second.version());
            }));
            awaitBlocked("cf05-late-add", lateAdd);
            release.countDown(); submit.get(10, TimeUnit.SECONDS);
            assertThatThrownBy(() -> lateAdd.get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(ApiException.class);
        }
        assertThat(jdbc.queryForObject("select count(*) from cf_project_member where project_id=?", Integer.class, second.id())).isZero();
    }

    @Test
    void earlyUpdateAndMemberAdditionForceSubmitToUseFreshVersion() throws Exception {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long member = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        tx.executeWithoutResult(s -> ProjectTestSupport.teamMember(jdbc, team, member));
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var actor = ProjectTestSupport.actor(leader, GlobalRole.STUDENT);
        var edited = projects.create(actor, draft(team, category));
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch changed = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> update = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-early-update'");
                projects.update(actor, edited.id(), new ProjectUpdateRequest("Early", "Description", category,
                    LocalDate.of(2026,10,1), LocalDate.of(2026,11,1), edited.version()));
                changed.countDown(); await(release);
            }));
            assertThat(changed.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> submit = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-after-update-submit'");
                review.transition(actor, edited.id(), InitialAction.SUBMIT, edited.version(), null);
            }));
            awaitBlocked("cf05-after-update-submit", submit);
            release.countDown(); update.get(10, TimeUnit.SECONDS);
            assertThatThrownBy(() -> submit.get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(ApiException.class);
        }
        var afterUpdate = projects.get(actor, edited.id());
        assertThat(afterUpdate.title()).isEqualTo("Early");
        assertThat(afterUpdate.status()).isEqualTo(com.campusflow.domain.enumeration.ProjectStatus.DRAFT);
        review.transition(actor, edited.id(), InitialAction.SUBMIT, afterUpdate.version(), null);
        assertThat(projects.history(actor, edited.id())).extracting(h -> h.eventType().name())
            .containsExactly("CREATED", "UPDATED", "SUBMITTED");

        var selected = projects.create(actor, draft(team, category));
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch changed = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> add = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-early-member'");
                members.addMember(actor, selected.id(), member, selected.version());
                changed.countDown(); await(release);
            }));
            assertThat(changed.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> submit = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-after-member-submit'");
                review.transition(actor, selected.id(), InitialAction.SUBMIT, selected.version(), null);
            }));
            awaitBlocked("cf05-after-member-submit", submit);
            release.countDown(); add.get(10, TimeUnit.SECONDS);
            assertThatThrownBy(() -> submit.get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(ApiException.class);
        }
        assertThat(members.members(actor, selected.id())).extracting(m -> m.user().id()).containsExactly(member);
        var afterAdd = projects.get(actor, selected.id());
        review.transition(actor, selected.id(), InitialAction.SUBMIT, afterAdd.version(), null);
        assertThat(projects.history(actor, selected.id())).extracting(h -> h.eventType().name())
            .containsExactly("CREATED", "MEMBER_ADDED", "SUBMITTED");
    }

    @Test
    void mentorReplacementAndDecisionSerializeInBothOrders() throws Exception {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long firstMentor = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_MENTOR"));
        long nextMentor = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_MENTOR"));
        long admin = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_ADMIN"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var l = ProjectTestSupport.actor(leader, GlobalRole.STUDENT);
        var old = ProjectTestSupport.actor(firstMentor, GlobalRole.MENTOR);
        var a = ProjectTestSupport.actor(admin, GlobalRole.ADMIN);
        for (InitialAction action : new InitialAction[] {InitialAction.APPROVE, InitialAction.REJECT}) {
            var p = projects.create(l, draft(team, category));
            p = review.assignMentor(a, p.id(), new MentorAssignmentRequest(firstMentor, p.version()));
            p = review.transition(l, p.id(), InitialAction.SUBMIT, p.version(), null);
            long id = p.id(), version = p.version();
            try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
                CountDownLatch changed = new CountDownLatch(1), release = new CountDownLatch(1);
                Future<?> replace = workers.submit(() -> tx.executeWithoutResult(s -> {
                    jdbc.execute("set local application_name='cf05-replace-first'");
                    review.assignMentor(a, id, new MentorAssignmentRequest(nextMentor, version));
                    changed.countDown(); await(release);
                }));
                assertThat(changed.await(10, TimeUnit.SECONDS)).isTrue();
                Future<?> decide = workers.submit(() -> tx.executeWithoutResult(s -> {
                    jdbc.execute("set local application_name='cf05-late-decision'");
                    review.transition(old, id, action, version, action == InitialAction.REJECT ? "Old mentor" : null);
                }));
                awaitBlocked("cf05-late-decision", decide);
                release.countDown(); replace.get(10, TimeUnit.SECONDS);
                assertThatThrownBy(() -> decide.get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(ApiException.class);
            }
            assertThat(projects.get(l, id).mentorId()).isEqualTo(nextMentor);
            assertThat(projects.get(l, id).status()).isEqualTo(com.campusflow.domain.enumeration.ProjectStatus.SUBMITTED);
            assertThat(jdbc.queryForObject("select count(*) from cf_project_history where project_id=? and event_type in ('APPROVED','REJECTED')",
                Integer.class, id)).isZero();

            var q = projects.create(l, draft(team, category));
            q = review.assignMentor(a, q.id(), new MentorAssignmentRequest(firstMentor, q.version()));
            q = review.transition(l, q.id(), InitialAction.SUBMIT, q.version(), null);
            long decisionId = q.id(), decisionVersion = q.version();
            try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
                CountDownLatch decided = new CountDownLatch(1), release = new CountDownLatch(1);
                Future<?> decide = workers.submit(() -> tx.executeWithoutResult(s -> {
                    jdbc.execute("set local application_name='cf05-decision-first'");
                    review.transition(old, decisionId, action, decisionVersion,
                        action == InitialAction.REJECT ? "Decision first" : null);
                    decided.countDown(); await(release);
                }));
                assertThat(decided.await(10, TimeUnit.SECONDS)).isTrue();
                Future<?> replace = workers.submit(() -> tx.executeWithoutResult(s -> {
                    jdbc.execute("set local application_name='cf05-late-replace'");
                    review.assignMentor(a, decisionId, new MentorAssignmentRequest(nextMentor, decisionVersion));
                }));
                awaitBlocked("cf05-late-replace", replace);
                release.countDown(); decide.get(10, TimeUnit.SECONDS);
                assertThatThrownBy(() -> replace.get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(ApiException.class);
            }
            assertThat(projects.get(l, decisionId).mentorId()).isEqualTo(firstMentor);
            assertThat(projects.get(l, decisionId).status()).isEqualTo(action == InitialAction.APPROVE ?
                com.campusflow.domain.enumeration.ProjectStatus.APPROVED : com.campusflow.domain.enumeration.ProjectStatus.REJECTED);
            assertThat(jdbc.queryForObject("select count(*) from cf_project_history where project_id=? and event_type=?",
                Integer.class, decisionId, action == InitialAction.APPROVE ? "APPROVED" : "REJECTED")).isEqualTo(1);
            assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type=?",
                Integer.class, decisionId, action == InitialAction.APPROVE ? "PROJECT_APPROVED" : "PROJECT_REJECTED")).isEqualTo(1);
        }
    }

    @Test
    void mentorAssignmentRechecksRoleAfterConcurrentUserLock() throws Exception {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long mentor = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_MENTOR"));
        long admin = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_ADMIN"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var p = projects.create(ProjectTestSupport.actor(leader, GlobalRole.STUDENT), draft(team, category));
        var a = ProjectTestSupport.actor(admin, GlobalRole.ADMIN);
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch demoting = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> role = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-role-change'");
                jdbc.query("select id from jhi_user where id=? for update", rs -> {}, mentor);
                jdbc.update("delete from jhi_user_authority where user_id=? and authority_name='ROLE_MENTOR'", mentor);
                jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,'ROLE_USER')", mentor);
                demoting.countDown(); await(release);
            }));
            assertThat(demoting.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> assign = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-assign-mentor'");
                review.assignMentor(a, p.id(), new MentorAssignmentRequest(mentor, p.version()));
            }));
            awaitBlocked("cf05-assign-mentor", assign);
            release.countDown(); role.get(10, TimeUnit.SECONDS);
            assertThatThrownBy(() -> assign.get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(ApiException.class);
        }
        assertThat(projects.get(ProjectTestSupport.actor(leader, GlobalRole.STUDENT), p.id()).mentorId()).isNull();
        assertThat(jdbc.queryForObject("select count(*) from cf_project_history where project_id=?", Integer.class, p.id())).isEqualTo(1);
    }

    @Test
    void mentorAssignmentAndRealAdminMutationsSerializeInBothOrders() throws Exception {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long admin = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_ADMIN"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var l = ProjectTestSupport.actor(leader, GlobalRole.STUDENT);
        var a = ProjectTestSupport.actor(admin, GlobalRole.ADMIN);
        for (AdminMutation mutation : AdminMutation.values()) {
            long target = adminMutableMentor();
            long version = jdbc.queryForObject("select version from jhi_user where id=?", Long.class, target);
            var p = projects.create(l, draft(team, category));
            try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
                CountDownLatch changed = new CountDownLatch(1), release = new CountDownLatch(1);
                Future<?> adminFirst = workers.submit(() -> tx.executeWithoutResult(s -> {
                    jdbc.execute("set local application_name='cf05-admin-first'");
                    mutateMentor(a, target, version, mutation);
                    changed.countDown(); await(release);
                }));
                if (!changed.await(10, TimeUnit.SECONDS)) {
                    if (adminFirst.isDone()) adminFirst.get(1, TimeUnit.SECONDS);
                    fail("Admin mutation did not reach the lock barrier: " + mutation);
                }
                Future<?> assign = workers.submit(() -> tx.executeWithoutResult(s -> {
                    jdbc.execute("set local application_name='cf05-assign-after-admin'");
                    review.assignMentor(a, p.id(), new MentorAssignmentRequest(target, p.version()));
                }));
                awaitBlocked("cf05-assign-after-admin", assign);
                release.countDown(); adminFirst.get(10, TimeUnit.SECONDS);
                assertThatThrownBy(() -> assign.get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(ApiException.class);
            }
            assertThat(projects.get(l, p.id()).mentorId()).isNull();
            assertThat(projects.history(l, p.id())).extracting(h -> h.eventType().name()).containsExactly("CREATED");

            long assignedTarget = adminMutableMentor();
            long assignedVersion = jdbc.queryForObject("select version from jhi_user where id=?", Long.class, assignedTarget);
            var assignedProject = projects.create(l, draft(team, category));
            try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
                CountDownLatch assigned = new CountDownLatch(1), release = new CountDownLatch(1);
                Future<?> assignmentFirst = workers.submit(() -> tx.executeWithoutResult(s -> {
                    jdbc.execute("set local application_name='cf05-assignment-first'");
                    review.assignMentor(a, assignedProject.id(), new MentorAssignmentRequest(assignedTarget,
                        assignedProject.version()));
                    assigned.countDown(); await(release);
                }));
                assertThat(assigned.await(10, TimeUnit.SECONDS)).isTrue();
                Future<?> adminAfter = workers.submit(() -> tx.executeWithoutResult(s -> {
                    jdbc.execute("set local application_name='cf05-admin-after-assign'");
                    // Preload the managed entity before its lock to exercise the warmed persistence context.
                    users.findOneWithAuthoritiesById(assignedTarget).orElseThrow();
                    mutateMentor(a, assignedTarget, assignedVersion, mutation);
                }));
                awaitBlocked("cf05-admin-after-assign", adminAfter);
                release.countDown(); assignmentFirst.get(10, TimeUnit.SECONDS);
                if (mutation == AdminMutation.BLOCK) adminAfter.get(10, TimeUnit.SECONDS);
                else assertThatThrownBy(() -> adminAfter.get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(ApiException.class);
            }
            assertThat(projects.get(l, assignedProject.id()).mentorId()).isEqualTo(assignedTarget);
            assertThat(projects.history(l, assignedProject.id())).extracting(h -> h.eventType().name())
                .containsExactly("CREATED", "MENTOR_ASSIGNED");
            if (mutation == AdminMutation.BLOCK)
                assertThat(jdbc.queryForObject("select activated from jhi_user where id=?", Boolean.class, assignedTarget)).isFalse();
            else assertThat(jdbc.queryForObject("select activated from jhi_user where id=?", Boolean.class, assignedTarget)).isTrue();
        }
    }

    @Test
    void categoryUseSerializesWithCategoryDeleteInBothOrders() throws Exception {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long admin = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_ADMIN"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        var l = ProjectTestSupport.actor(leader, GlobalRole.STUDENT);
        var a = ProjectTestSupport.actor(admin, GlobalRole.ADMIN);
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch created = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> useFirst = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-use-first'");
                projects.create(l, draft(team, category));
                created.countDown();
                await(release);
            }));
            assertThat(created.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> deleteSecond = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-delete-second'");
                categories.delete(a, category, 0);
            }));
            awaitBlocked("cf05-delete-second", deleteSecond);
            release.countDown();
            useFirst.get(10, TimeUnit.SECONDS);
            deleteSecond.get(10, TimeUnit.SECONDS);
            assertThat(jdbc.queryForMap("select active,deleted_at from cf_category where id=?", category))
                .containsEntry("active", false).containsEntry("deleted_at", null);
        }

        long deletedCategory = tx.execute(s -> ProjectTestSupport.category(jdbc));
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch deleting = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> deleteFirst = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-delete-first'");
                categories.delete(a, deletedCategory, 0);
                deleting.countDown();
                await(release);
            }));
            assertThat(deleting.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> useSecond = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-use-second'");
                projects.create(l, draft(team, deletedCategory));
            }));
            awaitBlocked("cf05-use-second", useSecond);
            release.countDown();
            deleteFirst.get(10, TimeUnit.SECONDS);
            assertThatThrownBy(() -> useSecond.get(10, TimeUnit.SECONDS))
                .hasCauseInstanceOf(ApiException.class);
            assertThat(jdbc.queryForObject("select count(*) from cf_project where category_id=?", Integer.class, deletedCategory)).isZero();
        }
    }

    @Test
    void categoryChangeSerializesWithDeleteAndDeactivationUsingWarmedJpa() throws Exception {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long admin = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_ADMIN"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        long oldCategory = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var l = ProjectTestSupport.actor(leader, GlobalRole.STUDENT);
        var a = ProjectTestSupport.actor(admin, GlobalRole.ADMIN);

        long usedCategory = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var useFirst = projects.create(l, draft(team, oldCategory));
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch changed = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> change = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-change-first'");
                projects.update(l, useFirst.id(), updateCategory(usedCategory, useFirst.version()));
                changed.countDown(); await(release);
            }));
            assertThat(changed.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> delete = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-delete-after-change'");
                categories.get(usedCategory); // managed Category is warmed before the row lock wait
                categories.delete(a, usedCategory, 0);
            }));
            awaitBlocked("cf05-delete-after-change", delete);
            release.countDown(); change.get(10, TimeUnit.SECONDS); delete.get(10, TimeUnit.SECONDS);
        }
        assertThat(projects.get(l, useFirst.id()).categoryId()).isEqualTo(usedCategory);
        assertThat(jdbc.queryForMap("select active,deleted_at from cf_category where id=?", usedCategory))
            .containsEntry("active", false).containsEntry("deleted_at", null);

        long deletedCategory = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var deleteFirst = projects.create(l, draft(team, oldCategory));
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch deleted = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> delete = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-delete-change-first'");
                categories.delete(a, deletedCategory, 0);
                deleted.countDown(); await(release);
            }));
            assertThat(deleted.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> change = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-change-after-delete'");
                projects.update(l, deleteFirst.id(), updateCategory(deletedCategory, deleteFirst.version()));
            }));
            awaitBlocked("cf05-change-after-delete", change);
            release.countDown(); delete.get(10, TimeUnit.SECONDS);
            assertThatThrownBy(() -> change.get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(ApiException.class);
        }
        assertThat(projects.get(l, deleteFirst.id()).categoryId()).isEqualTo(oldCategory);

        long inactiveCategory = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var inactiveProject = projects.create(l, draft(team, oldCategory));
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch deactivated = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> deactivate = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-deactivate-first'");
                deactivateCategory(a, inactiveCategory, 0);
                deactivated.countDown(); await(release);
            }));
            assertThat(deactivated.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> change = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-change-after-deactivate'");
                projects.update(l, inactiveProject.id(), updateCategory(inactiveCategory, inactiveProject.version()));
            }));
            awaitBlocked("cf05-change-after-deactivate", change);
            release.countDown(); deactivate.get(10, TimeUnit.SECONDS);
            assertThatThrownBy(() -> change.get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(ApiException.class);
        }
        assertThat(projects.get(l, inactiveProject.id()).categoryId()).isEqualTo(oldCategory);

        long deactivatedAfterUse = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var project = projects.create(l, draft(team, oldCategory));
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch changed = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> change = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-use-before-deactivate'");
                projects.update(l, project.id(), updateCategory(deactivatedAfterUse, project.version()));
                changed.countDown(); await(release);
            }));
            assertThat(changed.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> deactivate = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf05-deactivate-after-use'");
                categories.get(deactivatedAfterUse); // warm the JPA instance before waiting for FOR UPDATE
                deactivateCategory(a, deactivatedAfterUse, 0);
            }));
            awaitBlocked("cf05-deactivate-after-use", deactivate);
            release.countDown(); change.get(10, TimeUnit.SECONDS); deactivate.get(10, TimeUnit.SECONDS);
        }
        assertThat(projects.get(l, project.id()).categoryId()).isEqualTo(deactivatedAfterUse);
        assertThat(jdbc.queryForMap("select active,deleted_at from cf_category where id=?", deactivatedAfterUse))
            .containsEntry("active", false).containsEntry("deleted_at", null);
    }

    private static ProjectDraft draft(long team, long category) {
        return new ProjectDraft("Concurrent", "Description", team, category,
            LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1));
    }

    private static ProjectUpdateRequest updateCategory(long category, long version) {
        return new ProjectUpdateRequest("Changed category", "Description", category,
            LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1), version);
    }

    private void deactivateCategory(com.campusflow.access.Actor admin, long category, long expectedVersion) {
        try {
            Class<?> type = Class.forName("com.campusflow.account.CategoryUpdateRequest");
            var constructor = type.getDeclaredConstructor(); constructor.setAccessible(true);
            Object request = constructor.newInstance();
            for (String suffix : new String[] {"Kk", "Ru", "En"}) {
                var setter = type.getMethod("setName" + suffix, String.class); setter.setAccessible(true);
                setter.invoke(request, "CF05 " + category + " " + suffix);
            }
            var active = type.getMethod("setActive", Boolean.class); active.setAccessible(true);
            active.invoke(request, false);
            var version = type.getMethod("setExpectedVersion", Long.class); version.setAccessible(true);
            version.invoke(request, expectedVersion);
            var update = CategoryAdministrationService.class.getMethod("update", com.campusflow.access.Actor.class,
                long.class, type);
            update.invoke(categories, admin, category, request);
        } catch (InvocationTargetException exception) {
            if (exception.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new AssertionError(exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    private enum AdminMutation { ROLE, BLOCK, DELETE }

    private long adminMutableMentor() {
        return tx.execute(s -> {
            long id = ProjectTestSupport.user(jdbc, "ROLE_MENTOR");
            // The small generic fixture uses a one-character hash; CF-03's managed User validates 60 chars on update.
            jdbc.update("update jhi_user set password_hash=? where id=?", "x".repeat(60), id);
            return id;
        });
    }

    private void mutateMentor(com.campusflow.access.Actor admin, long target, long expectedVersion,
                              AdminMutation mutation) {
        if (mutation == AdminMutation.DELETE) {
            administration.delete(admin, target, expectedVersion);
            return;
        }
        try {
            // The CF-03 request record is package-private. Invoke the real administration service without
            // broadening production visibility solely for this cross-feature race regression.
            Class<?> type = Class.forName("com.campusflow.account.AdminUserUpdateRequest");
            var constructor = type.getDeclaredConstructor(String.class, String.class, String.class,
                GlobalRole.class, String.class, Boolean.class, Long.class);
            constructor.setAccessible(true);
            Object request = constructor.newInstance("Mentor", "Race", "cf05-mentor-" + target + "@example.test",
                mutation == AdminMutation.ROLE ? GlobalRole.STUDENT : GlobalRole.MENTOR,
                "en", mutation != AdminMutation.BLOCK, expectedVersion);
            var update = UserAdministrationService.class.getMethod("update", com.campusflow.access.Actor.class,
                long.class, type);
            update.invoke(administration, admin, target, request);
        } catch (InvocationTargetException exception) {
            if (exception.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new AssertionError(exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    private void awaitBlocked(String applicationName, Future<?> operation) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            Boolean blocked = jdbc.queryForObject("select exists(select 1 from pg_stat_activity " +
                "where application_name=? and wait_event_type='Lock')", Boolean.class, applicationName);
            if (Boolean.TRUE.equals(blocked)) return;
            if (operation.isDone()) return;
            Thread.sleep(25);
        }
        fail("Expected transaction to wait on category lock: " + applicationName + " activity=" +
            jdbc.queryForList("select application_name,state,wait_event_type,wait_event,left(query,100) query " +
                "from pg_stat_activity where datname=current_database()"));
    }
    private static void await(CountDownLatch latch) {
        try { if (!latch.await(10, TimeUnit.SECONDS)) throw new AssertionError("barrier timeout"); }
        catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new AssertionError(ex); }
    }
}
