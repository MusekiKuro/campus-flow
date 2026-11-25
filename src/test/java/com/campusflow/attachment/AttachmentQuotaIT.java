package com.campusflow.attachment;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

class AttachmentQuotaIT extends AttachmentTestSupport {

    @DynamicPropertySource
    static void quotaProperties(DynamicPropertyRegistry registry) {
        registry.add("campusflow.attachments.quota-bytes", AttachmentQuotaIT::oneSmallFileQuota);
        registry.add("campusflow.attachments.minimum-free-bytes", () -> 0);
    }

    @Test
    void quotaRejectionDoesNotInsertMetadataAndSoftDeleteDoesNotFreeStoredBytes() throws Exception {
        Fixture fixture = fixture();
        FileSample sample = validSamples()[0];
        var accepted = upload(fixture, fixture.leader(), sample);
        assertThat(accepted.getResponse().getStatus()).isEqualTo(201);
        long retainedId = body(accepted).path("id").asLong();

        var rejected = upload(fixture, fixture.leader(), sample);
        assertThat(rejected.getResponse().getStatus()).isEqualTo(507);
        assertThat(body(rejected).path("code").asString()).isEqualTo("attachment.storageQuotaExceeded");
        assertThat(attachmentCount(fixture)).isEqualTo(1);
        assertThat(AttachmentTestStorage.blobCount()).isEqualTo(1);
        assertThat(download(retainedId, fixture.leader()).getResponse().getContentAsByteArray()).containsExactly(sample.bytes());

        assertThat(delete(retainedId, fixture.leader(), 0).getResponse().getStatus()).isEqualTo(204);
        var afterDelete = upload(fixture, fixture.leader(), sample);
        assertThat(afterDelete.getResponse().getStatus()).isEqualTo(507);
        assertThat(body(afterDelete).path("code").asString()).isEqualTo("attachment.storageQuotaExceeded");
        assertThat(attachmentCount(fixture)).isZero();
        assertThat(AttachmentTestStorage.blobCount()).isEqualTo(1);
    }

    @Test
    void busyStorageReturns503AndCanBeRetriedAfterTheLockIsReleased() throws Exception {
        Fixture fixture = fixture();
        Path lockPath = Path.of(AttachmentTestStorage.directory(), ".quota.lock");
        try (var channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE); var lock = channel.lock()) {
            var rejected = upload(fixture, fixture.leader(), validSamples()[0]);
            assertThat(rejected.getResponse().getStatus()).isEqualTo(503);
            assertThat(body(rejected).path("code").asString()).isEqualTo("attachment.storageBusy");
            assertThat(attachmentCount(fixture)).isZero();
            assertThat(AttachmentTestStorage.blobCount()).isZero();
        }
        assertThat(upload(fixture, fixture.leader(), validSamples()[0]).getResponse().getStatus()).isEqualTo(201);
        assertThat(attachmentCount(fixture)).isEqualTo(1);
    }

    @Test
    void unsupportedStorageEntryReturns503WithoutCreatingMetadata() throws Exception {
        Fixture fixture = fixture();
        Path directory = Path.of(AttachmentTestStorage.directory());
        Files.createSymbolicLink(directory.resolve("unsupported"), directory.resolve("does-not-exist"));
        var rejected = upload(fixture, fixture.leader(), validSamples()[0]);
        assertThat(rejected.getResponse().getStatus()).isEqualTo(503);
        assertThat(body(rejected).path("code").asString()).isEqualTo("attachment.storageUnavailable");
        assertThat(attachmentCount(fixture)).isZero();
        assertThat(AttachmentTestStorage.blobCount()).isZero();
    }

    private static long oneSmallFileQuota() {
        try {
            return 3 * Math.max(4096L, Files.getFileStore(Path.of(AttachmentTestStorage.directory())).getBlockSize());
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }
}

class AttachmentSpaceIT extends AttachmentTestSupport {

    @DynamicPropertySource
    static void spaceProperties(DynamicPropertyRegistry registry) {
        registry.add("campusflow.attachments.minimum-free-bytes", () -> Long.MAX_VALUE);
    }

    @Test
    void lowFreeSpaceReturns507WithoutCreatingMetadata() throws Exception {
        Fixture fixture = fixture();
        var rejected = upload(fixture, fixture.leader(), validSamples()[0]);
        assertThat(rejected.getResponse().getStatus()).isEqualTo(507);
        assertThat(body(rejected).path("code").asString()).isEqualTo("attachment.storageSpaceLow");
        assertThat(attachmentCount(fixture)).isZero();
        assertThat(AttachmentTestStorage.blobCount()).isZero();
    }
}
