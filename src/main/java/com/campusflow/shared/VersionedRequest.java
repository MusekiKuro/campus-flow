package com.campusflow.shared;

import jakarta.validation.constraints.PositiveOrZero;

public record VersionedRequest(@PositiveOrZero long expectedVersion) {}
