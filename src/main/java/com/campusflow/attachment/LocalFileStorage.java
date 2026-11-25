package com.campusflow.attachment;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.FileStore;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class LocalFileStorage implements FileStorage {

    // This inode must remain in place while any application instance is running.
    private static final String QUOTA_LOCK = ".quota.lock";

    private final Path root;
    private final long quotaBytes;
    private final long minimumFreeBytes;
    private final ReentrantLock writerLock = new ReentrantLock();

    public LocalFileStorage(
        @Value("${campusflow.attachments.storage-directory:${CAMPUSFLOW_ATTACHMENTS_DIR:./var/campusflow-attachments}}") String directory,
        @Value("${campusflow.attachments.quota-bytes:1073741824}") long quotaBytes,
        @Value("${campusflow.attachments.minimum-free-bytes:268435456}") long minimumFreeBytes
    ) {
        if (quotaBytes <= 0 || minimumFreeBytes < 0) {
            throw new IllegalArgumentException("Attachment quota must be positive and free-space reserve must be nonnegative");
        }
        this.root = Path.of(directory).toAbsolutePath().normalize();
        this.quotaBytes = quotaBytes;
        this.minimumFreeBytes = minimumFreeBytes;
    }

    @Override
    public StorageObject put(InputStream input, long size, String mediaType) throws IOException {
        if (size < 0) throw new IOException("Attachment size must be nonnegative");
        return withWriterLock(directory -> {
            FileStore fileStore = Files.getFileStore(directory);
            long blockSize = Math.max(4096L, fileStore.getBlockSize());
            long incoming = chargedBytes(size, blockSize);
            long used = directoryUsage(directory, blockSize);
            if (incoming > quotaBytes || used > quotaBytes - incoming) throw quotaExceeded();
            requireFreeSpace(fileStore, incoming);

            String key = UUID.randomUUID().toString();
            Path destination = directory.resolve(key);
            boolean created = false;
            try {
                // CREATE_NEW never overwrites an existing blob. A new key is not exposed
                // to readers until its database transaction commits after this method.
                try (
                    FileChannel output = FileChannel.open(
                        destination,
                        StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.WRITE,
                        LinkOption.NOFOLLOW_LINKS
                    )
                ) {
                    created = true;
                    copyBounded(input, output, size);
                    output.force(true);
                }
                try (FileChannel parent = FileChannel.open(directory, StandardOpenOption.READ)) {
                    parent.force(true);
                }
                requireFreeSpace(fileStore, 0);
                return new StorageObject(key, size, mediaType);
            } catch (IOException | RuntimeException exception) {
                if (created) {
                    try {
                        Files.deleteIfExists(destination);
                    } catch (IOException cleanupFailure) {
                        // An orphan is retained and included in the next quota scan.
                        exception.addSuppressed(cleanupFailure);
                    }
                }
                throw exception;
            }
        });
    }

    @Override
    public InputStream open(String key) throws IOException {
        Path file = path(key);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Attachment is unavailable");
        return Files.newInputStream(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
    }

    @Override
    public void delete(String key) throws IOException {
        Path file = path(key);
        withWriterLock(directory -> {
            Files.deleteIfExists(directory.resolve(file.getFileName()));
            return null;
        });
    }

    private <T> T withWriterLock(StorageOperation<T> operation) throws IOException {
        if (!writerLock.tryLock()) throw busy();
        try {
            Files.createDirectories(root);
            Path directory = root.toRealPath();
            try (
                FileChannel channel = FileChannel.open(
                    directory.resolve(QUOTA_LOCK),
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE,
                    LinkOption.NOFOLLOW_LINKS
                )
            ) {
                // The shared volume's OS lock also serializes other JVMs/containers.
                try (FileLock lock = channel.tryLock()) {
                    if (lock == null) throw busy();
                    return operation.apply(directory);
                } catch (OverlappingFileLockException exception) {
                    throw busy();
                }
            }
        } catch (UnsupportedOperationException exception) {
            throw new IOException("Attachment filesystem does not support safe quota enforcement", exception);
        } finally {
            writerLock.unlock();
        }
    }

    private long directoryUsage(Path directory, long blockSize) throws IOException {
        long[] total = { 0 };
        Files.walkFileTree(
            directory,
            new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path current, BasicFileAttributes attributes) throws IOException {
                    addUsage(blockSize);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                    // Never follow links or silently skip unaccounted entries.
                    if (!attributes.isRegularFile()) throw new IOException("Unsupported attachment storage entry");
                    addUsage(chargedBytes(attributes.size(), blockSize));
                    return FileVisitResult.CONTINUE;
                }

                private void addUsage(long amount) throws StorageLimitException {
                    if (amount > quotaBytes || total[0] > quotaBytes - amount) throw quotaExceeded();
                    total[0] += amount;
                }
            }
        );
        return total[0];
    }

    private long chargedBytes(long size, long blockSize) throws StorageLimitException {
        long blocks = Math.max(1L, size / blockSize + (size % blockSize == 0 ? 0 : 1));
        if (blocks > quotaBytes / blockSize) throw quotaExceeded();
        return blocks * blockSize;
    }

    private void requireFreeSpace(FileStore fileStore, long incoming) throws IOException {
        long available = fileStore.getUsableSpace();
        if (available < minimumFreeBytes || incoming > available - minimumFreeBytes) {
            throw new StorageLimitException(StorageLimitException.Reason.FREE_SPACE_LOW);
        }
    }

    private static void copyBounded(InputStream input, FileChannel output, long expected) throws IOException {
        byte[] buffer = new byte[8192];
        long copied = 0;
        int count;
        while ((count = input.read(buffer, 0, (int) Math.min(buffer.length, Math.min(expected - copied, buffer.length) + 1))) != -1) {
            if (count > expected - copied) throw new IOException("Stored attachment size did not match its metadata");
            ByteBuffer bytes = ByteBuffer.wrap(buffer, 0, count);
            while (bytes.hasRemaining()) output.write(bytes);
            copied += count;
        }
        if (copied != expected) throw new IOException("Stored attachment size did not match its metadata");
    }

    private static StorageLimitException quotaExceeded() {
        return new StorageLimitException(StorageLimitException.Reason.QUOTA_EXCEEDED);
    }

    private static StorageLimitException busy() {
        return new StorageLimitException(StorageLimitException.Reason.BUSY);
    }

    private Path path(String key) {
        if (
            key == null || !key.matches("[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
        ) throw new IllegalArgumentException("Invalid storage key");
        Path resolved = root.resolve(key).normalize();
        if (!resolved.getParent().equals(root)) throw new IllegalArgumentException("Invalid storage key");
        return resolved;
    }

    @FunctionalInterface
    private interface StorageOperation<T> {
        T apply(Path directory) throws IOException;
    }
}
