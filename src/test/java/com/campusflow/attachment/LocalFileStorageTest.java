package com.campusflow.attachment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalFileStorageTest {

    @TempDir
    Path directory;

    @Test
    void acceptsTheExactQuotaAndPreservesExistingFilesWhenTheNextWriteIsRejected() throws Exception {
        long block = blockSize();
        var storage = storage(3 * block, 0);
        byte[] original = "retained".getBytes();
        var saved = storage.put(input(original), original.length, "text/plain");

        assertThatThrownBy(() -> storage.put(input(new byte[] { 1 }), 1, "text/plain")).isInstanceOfSatisfying(
            StorageLimitException.class,
            failure -> assertThat(failure.reason()).isEqualTo(StorageLimitException.Reason.QUOTA_EXCEEDED)
        );
        try (var existing = storage.open(saved.key())) {
            assertThat(existing.readAllBytes()).containsExactly(original);
        }
        assertThat(blobCount()).isEqualTo(1);
    }

    @Test
    void countsHiddenOrphanFilesAndNestedDirectoriesWithoutRemovingThem() throws Exception {
        long block = blockSize();
        Path hidden = Files.writeString(directory.resolve(".upload-old"), "temporary");
        Path nested = Files.createDirectory(directory.resolve("old"));
        Path orphan = Files.writeString(nested.resolve("orphan"), "retained");

        assertThatThrownBy(() -> storage(5 * block, 0).put(input(new byte[] { 1 }), 1, "text/plain")).isInstanceOfSatisfying(
            StorageLimitException.class,
            failure -> assertThat(failure.reason()).isEqualTo(StorageLimitException.Reason.QUOTA_EXCEEDED)
        );
        assertThat(Files.readString(hidden)).isEqualTo("temporary");
        assertThat(Files.readString(orphan)).isEqualTo("retained");

        var allowed = storage(6 * block, 0).put(input(new byte[] { 2 }), 1, "text/plain");
        try (var file = storage(6 * block, 0).open(allowed.key())) {
            assertThat(file.readAllBytes()).containsExactly(2);
        }
    }

    @Test
    void rejectsLowFreeSpaceWithoutAffectingExistingFiles() throws Exception {
        Path retained = Files.writeString(directory.resolve("retained"), "keep");
        var storage = storage(1_048_576, Long.MAX_VALUE);

        assertThatThrownBy(() -> storage.put(input(new byte[] { 1 }), 1, "text/plain")).isInstanceOfSatisfying(
            StorageLimitException.class,
            failure -> assertThat(failure.reason()).isEqualTo(StorageLimitException.Reason.FREE_SPACE_LOW)
        );
        assertThat(Files.readString(retained)).isEqualTo("keep");
        assertThat(blobCount()).isEqualTo(1);
    }

    @Test
    void removesPartialFilesForShortOrLongInputsAndAllowsASubsequentWrite() throws Exception {
        var storage = storage(1_048_576, 0);
        for (long expected : new long[] { 1, 3 }) {
            assertThatThrownBy(() -> storage.put(input(new byte[] { 1, 2 }), expected, "text/plain"))
                .isInstanceOf(IOException.class)
                .isNotInstanceOf(StorageLimitException.class);
            assertThat(blobCount()).isZero();
        }
        var saved = storage.put(input(new byte[] { 3, 4 }), 2, "text/plain");
        try (var file = storage.open(saved.key())) {
            assertThat(file.readAllBytes()).containsExactly(3, 4);
        }
    }

    @Test
    void rejectsUnsafeSymbolicLinksWithoutFollowingThem() throws Exception {
        Path external = Files.createTempFile(directory.getParent(), "quota-external-", ".txt");
        Files.writeString(external, "untouched");
        try {
            Files.createSymbolicLink(directory.resolve("link"), external);
            assertThatThrownBy(() -> storage(1_048_576, 0).put(input(new byte[] { 1 }), 1, "text/plain"))
                .isInstanceOf(IOException.class)
                .isNotInstanceOf(StorageLimitException.class);
            assertThat(Files.readString(external)).isEqualTo("untouched");
        } finally {
            Files.deleteIfExists(external);
        }
    }

    @Test
    void rejectsAnEnormousDeclaredSizeAndInvalidConfiguration() throws Exception {
        assertThatThrownBy(() -> storage(0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage(4096, -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage(1_048_576, 0).put(input(new byte[] { 1 }), Long.MAX_VALUE, "text/plain")).isInstanceOfSatisfying(
            StorageLimitException.class,
            failure -> assertThat(failure.reason()).isEqualTo(StorageLimitException.Reason.QUOTA_EXCEEDED)
        );
        assertThat(blobCount()).isZero();
    }

    @Test
    void anotherProcessHoldingTheFilesystemLockBlocksWritesUntilItReleasesTheLock() throws Exception {
        Path lockPath = directory.resolve(".quota.lock");
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classes = Path.of(LocalFileStorageTest.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        Process holder = new ProcessBuilder(java, "-cp", classes, LockHolder.class.getName(), lockPath.toString())
            .redirectErrorStream(true)
            .start();
        var reader = Executors.newSingleThreadExecutor();
        try {
            var ready = reader.submit(() -> new BufferedReader(new InputStreamReader(holder.getInputStream())).readLine());
            assertThat(ready.get(10, TimeUnit.SECONDS)).isEqualTo("locked");
            var storage = storage(1_048_576, 0);
            assertThatThrownBy(() -> storage.put(input(new byte[] { 1 }), 1, "text/plain")).isInstanceOfSatisfying(
                StorageLimitException.class,
                failure -> assertThat(failure.reason()).isEqualTo(StorageLimitException.Reason.BUSY)
            );
            assertThat(blobCount()).isZero();

            holder.getOutputStream().write('\n');
            holder.getOutputStream().flush();
            assertThat(holder.waitFor(10, TimeUnit.SECONDS)).isTrue();
            assertThat(holder.exitValue()).isZero();
            var saved = storage.put(input(new byte[] { 7 }), 1, "text/plain");
            try (var file = storage.open(saved.key())) {
                assertThat(file.readAllBytes()).containsExactly(7);
            }
        } finally {
            holder.destroyForcibly();
            reader.shutdownNow();
        }
    }

    private LocalFileStorage storage(long quota, long reserve) {
        return new LocalFileStorage(directory.toString(), quota, reserve);
    }

    private long blockSize() throws IOException {
        return Math.max(4096L, Files.getFileStore(directory).getBlockSize());
    }

    private long blobCount() throws IOException {
        try (var files = Files.list(directory)) {
            return files.filter(path -> !path.getFileName().toString().equals(".quota.lock")).count();
        }
    }

    private static ByteArrayInputStream input(byte[] bytes) {
        return new ByteArrayInputStream(bytes);
    }

    public static class LockHolder {

        public static void main(String[] args) throws Exception {
            try (
                var channel = FileChannel.open(Path.of(args[0]), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                var lock = channel.lock()
            ) {
                System.out.println("locked");
                System.out.flush();
                System.in.read();
            }
        }
    }
}
