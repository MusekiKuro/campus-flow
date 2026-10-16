package com.campusflow.notification;

import java.util.List;

public record PageNotificationDTO(List<NotificationDTO> content, int page, int size, long totalElements, int totalPages) {}
