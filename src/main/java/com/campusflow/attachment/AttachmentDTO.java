package com.campusflow.attachment;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

public record AttachmentDTO(long id, long projectId, @JsonInclude(JsonInclude.Include.NON_NULL) Long taskId,
                            String fileName, String mediaType,
                            long sizeBytes, AttachmentUserDTO uploadedBy, Instant uploadedAt, long version) {}

record AttachmentUserDTO(long id, String firstName, String lastName) {}
