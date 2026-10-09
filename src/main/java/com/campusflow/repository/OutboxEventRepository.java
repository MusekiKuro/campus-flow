package com.campusflow.repository;

import com.campusflow.domain.OutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {
    boolean existsByEventKey(String eventKey);
}
