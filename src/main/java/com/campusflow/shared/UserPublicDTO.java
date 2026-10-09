package com.campusflow.shared;

/** Public roster identity; contact, authorities and password never enter this projection. */
public record UserPublicDTO(Long id, String firstName, String lastName, String preferredLocale, Long version) {}
