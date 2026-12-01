package com.campusflow.attachment;

import com.campusflow.access.Actor;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.project.ProjectWriteGuard;
import com.campusflow.shared.ApiException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AttachmentService {

    private static final long MAX_FILE_BYTES = 20_971_520L;
    private static final Logger log = LoggerFactory.getLogger(AttachmentService.class);

    private final JdbcTemplate jdbc;
    private final ProjectWriteGuard writes;
    private final ProjectAccessPolicy access;
    private final FileStorage storage;
    private final FileTypeValidator validator;
    private final Clock clock;

    public AttachmentService(
        JdbcTemplate jdbc,
        ProjectWriteGuard writes,
        ProjectAccessPolicy access,
        FileStorage storage,
        FileTypeValidator validator,
        Clock clock
    ) {
        this.jdbc = jdbc;
        this.writes = writes;
        this.access = access;
        this.storage = storage;
        this.validator = validator;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<AttachmentDTO> list(Actor actor, long projectId, Long taskId) {
        access.requireContentRead(actor, projectId);
        if (taskId != null) requireLiveTask(projectId, taskId, false);
        String taskFilter = taskId == null ? "" : "and f.task_id=? ";
        String sql =
            "select f.id,f.project_id,f.task_id,f.original_filename,f.media_type,f.size_bytes,f.uploaded_at,f.version," +
            "u.id uploader_id,u.first_name,u.last_name from cf_file_attachment f " +
            "join jhi_user u on u.id=f.uploaded_by_user_id " +
            "where f.project_id=? and f.deleted_at is null " +
            taskFilter +
            "and (f.task_id is null or exists(select 1 from cf_task t where t.id=f.task_id " +
            "and t.project_id=f.project_id and t.deleted_at is null)) order by f.uploaded_at,f.id";
        if (taskId == null) return jdbc.query(sql, AttachmentService::map, projectId);
        return jdbc.query(sql, AttachmentService::map, projectId, taskId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AttachmentDTO upload(Actor actor, long projectId, Long taskId, MultipartFile file) {
        ProjectWriteGuard.LockedProject project = writes.lockProject(projectId);
        writes.lockUsers(actor.userId());
        writes.requireRead(actor, project);
        requireWritable(project.status());
        requireWriteActor(actor, project);
        if (taskId != null) requireLiveTask(project.id(), taskId, true);

        if (file == null || file.isEmpty()) throw invalid();
        if (file.getSize() > MAX_FILE_BYTES) throw tooLarge();
        String filename = file.getOriginalFilename();
        byte[] bytes;
        try (InputStream input = file.getInputStream()) {
            bytes = readBounded(input);
        } catch (IOException exception) {
            throw invalid();
        }
        String mediaType = validator.validate(filename, file.getContentType(), bytes);
        String safeFilename = filename;
        if (
            !TransactionSynchronizationManager.isActualTransactionActive() || !TransactionSynchronizationManager.isSynchronizationActive()
        ) {
            throw new IllegalStateException("Attachment upload must run in a transaction");
        }
        FileStorage.StorageObject stored;
        try {
            stored = storage.put(new ByteArrayInputStream(bytes), bytes.length, mediaType);
        } catch (StorageLimitException exception) {
            throw switch (exception.reason()) {
                case QUOTA_EXCEEDED -> new ApiException(HttpStatus.INSUFFICIENT_STORAGE, "attachment.storageQuotaExceeded");
                case FREE_SPACE_LOW -> new ApiException(HttpStatus.INSUFFICIENT_STORAGE, "attachment.storageSpaceLow");
                case BUSY -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "attachment.storageBusy");
            };
        } catch (IOException exception) {
            log.error("Could not store attachment; no attachment metadata was written", exception);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "attachment.storageUnavailable");
        }
        registerRollbackCleanup(stored.key());

        Instant now = clock.instant();
        long id = jdbc.queryForObject(
            "insert into cf_file_attachment(project_id,task_id,uploaded_by_user_id,original_filename," +
                "storage_key,media_type,size_bytes,uploaded_at,created_by_user_id,updated_by_user_id,created_at,updated_at) " +
                "values (?,?,?,?,?,?,?,?,?,?,?,?) returning id",
            Long.class,
            project.id(),
            taskId,
            actor.userId(),
            safeFilename,
            stored.key(),
            mediaType,
            bytes.length,
            Timestamp.from(now),
            actor.userId(),
            actor.userId(),
            Timestamp.from(now),
            Timestamp.from(now)
        );
        return attachment(project.id(), id);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DownloadResult download(Actor actor, long attachmentId) {
        AttachmentIdentity identity = activeIdentity(attachmentId);
        access.requireContentRead(actor, identity.projectId());
        if (identity.taskId() != null) requireLiveTask(identity.projectId(), identity.taskId(), false);
        try {
            return new DownloadResult(identity.filename(), identity.mediaType(), identity.size(), storage.open(identity.storageKey()));
        } catch (IOException | IllegalArgumentException exception) {
            throw new IllegalStateException("Could not read attachment", exception);
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(Actor actor, long attachmentId, long expectedVersion) {
        AttachmentIdentity initial = activeIdentity(attachmentId);
        ProjectWriteGuard.LockedProject project = writes.lockProject(initial.projectId());
        writes.lockUsers(actor.userId(), initial.uploaderId());
        writes.requireRead(actor, project);
        requireWritable(project.status());
        if (initial.taskId() != null) requireLiveTask(project.id(), initial.taskId(), true);

        AttachmentIdentity current = lockActiveIdentity(attachmentId, project.id());
        if (actor.role() != GlobalRole.ADMIN && actor.userId() != current.uploaderId()) throw ApiException.forbidden();
        if (current.version() != expectedVersion) throw ApiException.conflict("version.conflict");
        Instant now = clock.instant();
        int changed = jdbc.update(
            "update cf_file_attachment set deleted_at=?,deleted_by_user_id=?,updated_at=?," +
                "updated_by_user_id=?,version=version+1 where id=? and project_id=? and version=? and deleted_at is null",
            Timestamp.from(now),
            actor.userId(),
            Timestamp.from(now),
            actor.userId(),
            attachmentId,
            project.id(),
            expectedVersion
        );
        if (changed != 1) throw ApiException.conflict("version.conflict");
    }

    private void registerRollbackCleanup(String key) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            deleteBlob(key);
            throw new IllegalStateException("Attachment upload must run in a transaction");
        }
        TransactionSynchronizationManager.registerSynchronization(
            new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) deleteBlob(key);
                    else if (status != STATUS_COMMITTED) {
                        // A failed commit acknowledgement can still mean the row committed.
                        log.warn("Attachment transaction outcome is unknown; retaining its blob for reconciliation");
                    }
                }
            }
        );
    }

    private void deleteBlob(String key) {
        try {
            storage.delete(key);
        } catch (IOException exception) {
            // Cleanup is best effort. Retained bytes are charged by the storage quota.
            log.warn("Could not clean up uncommitted attachment; retaining its blob", exception);
        }
    }

    private AttachmentDTO attachment(long projectId, long id) {
        return jdbc.query(
            "select f.id,f.project_id,f.task_id,f.original_filename,f.media_type,f.size_bytes,f.uploaded_at,f.version," +
                "u.id uploader_id,u.first_name,u.last_name from cf_file_attachment f " +
                "join jhi_user u on u.id=f.uploaded_by_user_id where f.id=? and f.project_id=? and f.deleted_at is null",
            rs -> {
                if (!rs.next()) throw ApiException.notFound();
                return map(rs, 0);
            },
            id,
            projectId
        );
    }

    private AttachmentIdentity activeIdentity(long id) {
        return jdbc.query(
            "select id,project_id,task_id,uploaded_by_user_id,original_filename,storage_key,media_type," +
                "size_bytes,version,deleted_at from cf_file_attachment where id=?",
            rs -> {
                if (!rs.next() || rs.getTimestamp("deleted_at") != null) throw ApiException.notFound();
                return identity(rs);
            },
            id
        );
    }

    private AttachmentIdentity lockActiveIdentity(long id, long projectId) {
        return jdbc.query(
            "select id,project_id,task_id,uploaded_by_user_id,original_filename,storage_key,media_type," +
                "size_bytes,version,deleted_at from cf_file_attachment where id=? and project_id=? for update",
            rs -> {
                if (!rs.next() || rs.getTimestamp("deleted_at") != null) throw ApiException.notFound();
                return identity(rs);
            },
            id,
            projectId
        );
    }

    private static AttachmentIdentity identity(ResultSet rs) throws SQLException {
        return new AttachmentIdentity(
            rs.getLong("id"),
            rs.getLong("project_id"),
            (Long) rs.getObject("task_id"),
            rs.getLong("uploaded_by_user_id"),
            rs.getString("original_filename"),
            rs.getString("storage_key"),
            rs.getString("media_type"),
            rs.getLong("size_bytes"),
            rs.getLong("version")
        );
    }

    private static AttachmentDTO map(ResultSet rs, int row) throws SQLException {
        return new AttachmentDTO(
            rs.getLong("id"),
            rs.getLong("project_id"),
            (Long) rs.getObject("task_id"),
            rs.getString("original_filename"),
            rs.getString("media_type"),
            rs.getLong("size_bytes"),
            new AttachmentUserDTO(rs.getLong("uploader_id"), safe(rs.getString("first_name")), safe(rs.getString("last_name"))),
            rs.getTimestamp("uploaded_at").toInstant(),
            rs.getLong("version")
        );
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private void requireLiveTask(long projectId, long taskId, boolean lock) {
        Integer found = jdbc.query(
            "select id from cf_task where id=? and project_id=? and deleted_at is null" + (lock ? " for update" : ""),
            rs -> rs.next() ? 1 : 0,
            taskId,
            projectId
        );
        if (found == 0) throw ApiException.notFound();
    }

    private static void requireWritable(ProjectStatus status) {
        if (status == ProjectStatus.REVIEW || status == ProjectStatus.COMPLETED) throw ApiException.conflict("state.conflict");
    }

    private static void requireWriteActor(Actor actor, ProjectWriteGuard.LockedProject project) {
        if (actor.role() == GlobalRole.MENTOR && !Long.valueOf(actor.userId()).equals(project.mentorId())) throw ApiException.notFound();
    }

    private static byte[] readBounded(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > MAX_FILE_BYTES) throw tooLarge();
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "attachment.invalid");
    }

    private static ApiException tooLarge() {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "attachment.tooLarge");
    }

    private record AttachmentIdentity(
        long id,
        long projectId,
        Long taskId,
        long uploaderId,
        String filename,
        String storageKey,
        String mediaType,
        long size,
        long version
    ) {}

    public record DownloadResult(String filename, String mediaType, long size, InputStream content) {}
}
