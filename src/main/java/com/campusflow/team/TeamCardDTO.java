package com.campusflow.team;

import java.util.List;

/** Exact public catalog projection; project data stays behind project access policy. */
public record TeamCardDTO(Long teamId, String name, List<String> memberNames, int memberCount,
                          List<String> categoryNames, List<String> mentorNames, TeamActivity teamActivity) {}
