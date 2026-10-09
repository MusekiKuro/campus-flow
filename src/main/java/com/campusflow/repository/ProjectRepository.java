package com.campusflow.repository;

import com.campusflow.domain.Project;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface ProjectRepository extends JpaRepository<Project, Long>, JpaSpecificationExecutor<Project> {
    java.util.Optional<Project> findByIdAndDeletedAtIsNull(Long id);
}
