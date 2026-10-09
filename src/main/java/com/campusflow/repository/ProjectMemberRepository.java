package com.campusflow.repository;

import com.campusflow.domain.ProjectMember;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectMemberRepository extends JpaRepository<ProjectMember, Long> {
    java.util.Optional<ProjectMember> findFirstByProjectIdAndUserIdAndLeftAtIsNull(Long projectId, Long userId);
}
