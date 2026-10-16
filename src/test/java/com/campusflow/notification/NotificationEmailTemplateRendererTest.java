package com.campusflow.notification;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class NotificationEmailTemplateRendererTest {

    private final NotificationEmailTemplateRenderer renderer = new NotificationEmailTemplateRenderer();

    @Test
    void rendersGenericEmailTemplatesForKazakhRussianAndEnglish() {
        EmailMessage kazakh = renderer.render("student@example.invalid", "kk");
        EmailMessage russian = renderer.render("student@example.invalid", "ru-KZ");
        EmailMessage english = renderer.render("student@example.invalid", "en-US");

        assertThat(kazakh.locale()).isEqualTo("kk");
        assertThat(kazakh.subject()).isEqualTo("CampusFlow хабарламасы");
        assertThat(kazakh.textBody()).contains("CampusFlow").isNotBlank();
        assertThat(kazakh.htmlBody()).contains("CampusFlow").isNotBlank();

        assertThat(russian.locale()).isEqualTo("ru");
        assertThat(russian.subject()).isEqualTo("Уведомление CampusFlow");
        assertThat(russian.textBody()).contains("CampusFlow").isNotBlank();
        assertThat(russian.htmlBody()).contains("CampusFlow").isNotBlank();

        assertThat(english.locale()).isEqualTo("en");
        assertThat(english.subject()).isEqualTo("CampusFlow notification");
        assertThat(english.textBody()).contains("CampusFlow").isNotBlank();
        assertThat(english.htmlBody()).contains("CampusFlow").isNotBlank();
    }
}
