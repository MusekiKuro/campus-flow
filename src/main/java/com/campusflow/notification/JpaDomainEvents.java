package com.campusflow.notification;

import com.campusflow.domain.OutboxEvent;
import com.campusflow.repository.OutboxEventRepository;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class JpaDomainEvents implements DomainEvents {

    private final OutboxEventRepository outbox;

    public JpaDomainEvents(OutboxEventRepository outbox) {
        this.outbox = outbox;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(BusinessEvent event) {
        Objects.requireNonNull(event);
        OutboxEvent row = new OutboxEvent();
        row.setEventId(event.id());
        row.setEventKey(event.eventKey());
        row.setEventType(event.eventType());
        row.setObjectId(event.objectId());
        row.setProjectId(event.projectId());
        row.setOccurredAt(event.occurredAt());
        row.setAvailableAt(event.occurredAt());
        row.setRetryCount(0);

        Map<String, Object> payload = new HashMap<>();
        payload.put("actorId", event.payload().actorId());
        if (event.payload().subjectUserId() != null) payload.put("subjectUserId", event.payload().subjectUserId());
        if (event.payload().detailCode() != null) payload.put("detailCode", event.payload().detailCode());
        row.setPayloadJson(payload);
        outbox.saveAndFlush(row);
    }
}
