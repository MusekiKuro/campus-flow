package com.campusflow.notification;

import java.util.Locale;
import java.util.ResourceBundle;
import org.springframework.stereotype.Component;

/** Renders a privacy-safe, generic notification email in the delivery's captured locale. */
@Component
public class NotificationEmailTemplateRenderer {

    private static final String TEMPLATE_BUNDLE = "templates.mail.campusflow.notification";

    public EmailMessage render(String recipientAddress, String locale) {
        String language = NotificationText.locale(locale);
        ResourceBundle template = ResourceBundle.getBundle(
            TEMPLATE_BUNDLE,
            Locale.forLanguageTag(language),
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)
        );
        return new EmailMessage(
            recipientAddress,
            language,
            template.getString("subject"),
            template.getString("text"),
            template.getString("html")
        );
    }
}
