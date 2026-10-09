package com.campusflow.repository;

import com.campusflow.domain.TeamMembershipRequest;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TeamMembershipRequestRepository extends JpaRepository<TeamMembershipRequest, Long> {}
