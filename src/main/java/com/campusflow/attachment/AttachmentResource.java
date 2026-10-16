package com.campusflow.attachment;

import com.campusflow.account.SessionGuard;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class AttachmentResource {

    private final AttachmentService attachments;
    private final SessionGuard sessions;

    public AttachmentResource(AttachmentService attachments, SessionGuard sessions) {
        this.attachments = attachments;
        this.sessions = sessions;
    }

    @GetMapping("/api/attachments")
    public List<AttachmentDTO> list(@RequestParam @Min(1) long projectId,
                                    @RequestParam(required = false) @Positive Long taskId) {
        return attachments.list(sessions.currentActor(), projectId, taskId);
    }

    @PostMapping(path = "/api/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AttachmentDTO upload(@RequestParam @Min(1) long projectId,
                                @RequestParam(required = false) @Positive Long taskId,
                                @RequestPart("file") MultipartFile file) {
        return attachments.upload(sessions.currentActor(), projectId, taskId, file);
    }

    @DeleteMapping("/api/attachments/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable @Min(1) long id, @RequestParam @Min(0) long expectedVersion) {
        attachments.delete(sessions.currentActor(), id, expectedVersion);
    }

    @GetMapping("/api/attachments/{id}/content")
    public ResponseEntity<InputStreamResource> download(@PathVariable @Min(1) long id) {
        AttachmentService.DownloadResult file = attachments.download(sessions.currentActor(), id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(file.mediaType()));
        headers.setContentLength(file.size());
        headers.set(HttpHeaders.CONTENT_DISPOSITION, contentDisposition(file.filename()));
        headers.set("X-Content-Type-Options", "nosniff");
        headers.setCacheControl("private, no-store");
        return new ResponseEntity<>(new InputStreamResource(file.content()), headers, HttpStatus.OK);
    }

    private static String contentDisposition(String untrustedName) {
        String leaf = untrustedName.replace('\\', '/');
        leaf = leaf.substring(leaf.lastIndexOf('/') + 1);
        StringBuilder safe = new StringBuilder();
        for (int index = 0; index < leaf.length(); index++) {
            char character = leaf.charAt(index);
            if (Character.isISOControl(character) || character == '"' || character == ';' || character == '\\') safe.append('_');
            else safe.append(character);
        }
        String filename = safe.toString().strip();
        while (filename.startsWith(".")) filename = filename.substring(1);
        if (filename.isBlank()) filename = "download";
        String fallback = filename.replaceAll("[^A-Za-z0-9._ -]", "_");
        String encoded = URLEncoder.encode(filename, StandardCharsets.UTF_8).replace("+", "%20");
        return "attachment; filename=\"" + fallback + "\"; filename*=UTF-8''" + encoded;
    }
}
