package com.campusflow.attachment;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class LocalFileStorage implements FileStorage {

    private final Path root;

    public LocalFileStorage(@Value("${campusflow.attachments.storage-directory:${CAMPUSFLOW_ATTACHMENTS_DIR:./var/campusflow-attachments}}") String directory) {
        this.root = Path.of(directory).toAbsolutePath().normalize();
    }

    @Override
    public StorageObject put(InputStream input, long size, String mediaType) throws IOException {
        Files.createDirectories(root);
        String key = UUID.randomUUID().toString();
        Path destination = path(key);
        Path temporary = root.resolve(key + ".upload");
        try {
            Files.copy(input, temporary);
            if (Files.size(temporary) != size) throw new IOException("Stored attachment size did not match its metadata");
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
            return new StorageObject(key, size, mediaType);
        } catch (IOException | RuntimeException exception) {
            Files.deleteIfExists(temporary);
            Files.deleteIfExists(destination);
            throw exception;
        }
    }

    @Override
    public InputStream open(String key) throws IOException {
        Path file = path(key);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Attachment is unavailable");
        return Files.newInputStream(file, StandardOpenOption.READ);
    }

    @Override
    public void delete(String key) throws IOException {
        Files.deleteIfExists(path(key));
    }

    private Path path(String key) {
        if (key == null || !key.matches("[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"))
            throw new IllegalArgumentException("Invalid storage key");
        Path resolved = root.resolve(key).normalize();
        if (!resolved.getParent().equals(root)) throw new IllegalArgumentException("Invalid storage key");
        return resolved;
    }
}
