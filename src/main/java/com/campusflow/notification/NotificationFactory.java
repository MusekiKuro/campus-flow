package com.campusflow.notification;

import com.campusflow.domain.enumeration.NotificationChannel;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Component;

@Component
public class NotificationFactory {

    private final Map<NotificationChannel, NotificationStrategy> strategies;

    public NotificationFactory(List<NotificationStrategy> strategies) {
        EnumMap<NotificationChannel, NotificationStrategy> byChannel = new EnumMap<>(NotificationChannel.class);
        for (NotificationStrategy strategy : strategies) {
            Objects.requireNonNull(strategy, "Notification strategy is required");
            NotificationStrategy duplicate = byChannel.putIfAbsent(strategy.channel(), strategy);
            if (duplicate != null) throw new IllegalStateException("Multiple notification strategies for " + strategy.channel());
        }
        this.strategies = Map.copyOf(byChannel);
    }

    public NotificationStrategy forChannel(NotificationChannel channel) {
        Objects.requireNonNull(channel, "Notification channel is required");
        NotificationStrategy strategy = strategies.get(channel);
        if (strategy == null) throw new IllegalArgumentException("No notification strategy registered for " + channel);
        return strategy;
    }
}
