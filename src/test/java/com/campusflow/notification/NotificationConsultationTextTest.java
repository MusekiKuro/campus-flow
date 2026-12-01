package com.campusflow.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class NotificationConsultationTextTest {

    @Test
    void consultationEventsHaveDistinctTitlesAndBodiesInAllThreeLanguages() {
        for (NotificationType type : List.of(NotificationType.CONSULTATION_BOOKED, NotificationType.CONSULTATION_CANCELLED)) {
            String kkTitle = NotificationText.title(type, "kk");
            String ruTitle = NotificationText.title(type, "ru");
            String enTitle = NotificationText.title(type, "en");
            assertThat(List.of(kkTitle, ruTitle, enTitle))
                .doesNotHaveDuplicates()
                .allSatisfy(t -> assertThat(t).isNotBlank());
            String kkBody = NotificationText.body(type, "kk", null);
            String ruBody = NotificationText.body(type, "ru", null);
            String enBody = NotificationText.body(type, "en", null);
            assertThat(List.of(kkBody, ruBody, enBody))
                .doesNotHaveDuplicates()
                .allSatisfy(t -> assertThat(t).isNotBlank());
        }
        assertThat(NotificationText.title(NotificationType.CONSULTATION_BOOKED, "en")).isNotEqualTo(
            NotificationText.title(NotificationType.CONSULTATION_CANCELLED, "en")
        );
    }
}
