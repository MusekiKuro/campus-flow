package com.campusflow.attachment;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=8")
class AttachmentConcurrencyIT extends AttachmentTestSupport {
    @Autowired AttachmentService attachments;

    @Test
    void aUploadWaitingBehindFinalSubmitCannotCommitMetadataOrLeaveAnOrphan() throws Exception {
        Fixture fixture = fixture();
        task(fixture, "DONE");
        long expectedProjectVersion = projectVersion(fixture);

        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch submittedButUncommitted = new CountDownLatch(1);
            CountDownLatch allowSubmitCommit = new CountDownLatch(1);
            Future<?> submit = workers.submit(() -> tx.executeWithoutResult(status -> {
                finalReview.submit(fixture.leader().actor(), fixture.projectId(), expectedProjectVersion);
                submittedButUncommitted.countDown();
                await(allowSubmitCommit);
            }));
            assertThat(submittedButUncommitted.await(10, TimeUnit.SECONDS)).isTrue();

            java.util.concurrent.atomic.AtomicInteger responseStatus = new java.util.concurrent.atomic.AtomicInteger();
            Future<Integer> upload = workers.submit(() -> {
                try {
                    tx.executeWithoutResult(status -> {
                        jdbc.execute("set local application_name='cf11-upload-after-submit'");
                        try {
                            responseStatus.set(upload(fixture, fixture.leader(), validSamples()[0]).getResponse().getStatus());
                        } catch (Exception exception) {
                            throw new IllegalStateException(exception);
                        }
                    });
                } catch (UnexpectedRollbackException expectedWhenApiReturnsConflict) {
                    if (responseStatus.get() != 409) throw expectedWhenApiReturnsConflict;
                }
                return responseStatus.get();
            });
            awaitBlocked("cf11-upload-after-submit", upload);
            allowSubmitCommit.countDown();
            submit.get(10, TimeUnit.SECONDS);

            assertThat(upload.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class, fixture.projectId())).isEqualTo("REVIEW");
        Integer capturedMembers = tx.execute(status -> jdbc.queryForObject(
            "select count(*) from cf_submission_member_snapshot where project_id=? and submission_number=1",
            Integer.class, fixture.projectId()));
        assertThat(capturedMembers).isEqualTo(2);
        assertThat(attachmentCount(fixture)).isZero();
        assertThat(AttachmentTestStorage.blobCount()).isZero();
    }

    @Test
    void aDeleteHoldingTheAggregateLockCommitsBeforeFinalSubmit() throws Exception {
        Fixture fixture = fixture();
        task(fixture, "DONE");
        long attachmentId = body(upload(fixture, fixture.leader(), validSamples()[0])).path("id").asLong();

        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch deletedButUncommitted = new CountDownLatch(1);
            CountDownLatch allowDeleteCommit = new CountDownLatch(1);
            Future<?> delete = workers.submit(() -> tx.executeWithoutResult(status -> {
                writes.lockProject(fixture.projectId());
                attachments.delete(fixture.leader().actor(), attachmentId, 0);
                deletedButUncommitted.countDown();
                await(allowDeleteCommit);
            }));
            assertThat(deletedButUncommitted.await(10, TimeUnit.SECONDS)).isTrue();

            Future<?> submit = workers.submit(() -> tx.executeWithoutResult(status -> {
                jdbc.execute("set local application_name='cf11-submit-after-delete'");
                finalReview.submit(fixture.leader().actor(), fixture.projectId(), projectVersion(fixture));
            }));
            awaitBlocked("cf11-submit-after-delete", submit);
            allowDeleteCommit.countDown();
            delete.get(10, TimeUnit.SECONDS);
            submit.get(10, TimeUnit.SECONDS);
        }

        assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class, fixture.projectId())).isEqualTo("REVIEW");
        assertThat(jdbc.queryForObject("select deleted_at is not null and deleted_by_user_id=? from cf_file_attachment where id=?",
            Boolean.class, fixture.leader().id(), attachmentId)).isTrue();
        assertThat(AttachmentTestStorage.blobCount()).isEqualTo(1);
    }

    private void awaitBlocked(String applicationName, Future<?> future) throws InterruptedException, ExecutionException, TimeoutException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (future.isDone()) throw new AssertionError("Transaction finished before it waited for the aggregate lock");
            Boolean blocked = jdbc.queryForObject("select exists(select 1 from pg_stat_activity where application_name=? " +
                "and wait_event_type='Lock')", Boolean.class, applicationName);
            if (Boolean.TRUE.equals(blocked)) return;
            Thread.sleep(25);
        }
        throw new AssertionError("No PostgreSQL lock wait observed for " + applicationName);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) throw new AssertionError("Timed out waiting to release aggregate transaction");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
