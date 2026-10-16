package com.campusflow.repository;

import com.campusflow.domain.SessionRecord;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SessionRecordRepository extends JpaRepository<SessionRecord, Long> {
    Optional<SessionRecord> findBySessionId(UUID sessionId);
}
