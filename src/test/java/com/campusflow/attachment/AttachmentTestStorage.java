package com.campusflow.attachment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

/** Isolated temporary storage for attachment integration tests. */
public final class AttachmentTestStorage {

    private static final Path DIRECTORY = createDirectory();

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(AttachmentTestStorage::deleteDirectory));
    }

    private AttachmentTestStorage() {}

    public static String directory() {
        return DIRECTORY.toString();
    }

    public static int blobCount() throws IOException {
        try (var files = Files.list(DIRECTORY)) {
            return (int) files
                .filter(Files::isRegularFile)
                .filter(file -> !file.getFileName().toString().equals(".quota.lock"))
                .count();
        }
    }

    public static void clear() throws IOException {
        try (var files = Files.list(DIRECTORY)) {
            for (Path file : files.toList()) {
                if (!file.getFileName().toString().equals(".quota.lock")) Files.deleteIfExists(file);
            }
        }
    }

    private static Path createDirectory() {
        try {
            return Files.createTempDirectory("campusflow-attachments-it-");
        } catch (IOException exception) {
            throw new IllegalStateException("Could not create attachment test storage", exception);
        }
    }

    private static void deleteDirectory() {
        try (var paths = Files.walk(DIRECTORY)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // Best-effort cleanup of this test-owned temporary directory.
        }
    }
}
