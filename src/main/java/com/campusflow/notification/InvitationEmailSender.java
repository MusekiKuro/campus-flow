package com.campusflow.notification;

import java.util.Locale;
import java.util.ResourceBundle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Sends the invitation directly through the configured gateway and deliberately bypasses the outbox: the outbox
 * persists the rendered envelope, which would store the one-time token in plain text. Failures are never retried
 * automatically; the administrator can resend or copy the link. The token and address are never logged.
 */
@Component
public class InvitationEmailSender {

    private static final Logger log = LoggerFactory.getLogger(InvitationEmailSender.class);
    private static final String TEMPLATE_BUNDLE = "templates.mail.campusflow.invitation";
    private final ObjectProvider<EmailGateway> gateway;
    private final boolean enabled;

    public InvitationEmailSender(
        ObjectProvider<EmailGateway> gateway,
        @Value("${campusflow.notifications.email.enabled:false}") boolean enabled
    ) {
        this.gateway = gateway;
        this.enabled = enabled;
    }

    public boolean send(String recipient, String locale, String link, int validDays, String idempotencyKey) {
        EmailGateway target = enabled ? gateway.getIfAvailable() : null;
        if (target == null) return false;
        try {
            String language = NotificationText.locale(locale);
            ResourceBundle template = ResourceBundle.getBundle(
                TEMPLATE_BUNDLE,
                Locale.forLanguageTag(language),
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)
            );
            EmailMessage message = new EmailMessage(
                recipient,
                language,
                template.getString("subject"),
                fill(template.getString("text"), link, validDays),
                fill(template.getString("html"), link, validDays)
            );
            EmailSendResult result = target.sendOutcome(message, idempotencyKey).result();
            return result == EmailSendResult.CONFIRMED;
        } catch (RuntimeException exception) {
            log.warn("Invitation email was not sent: {}", exception.getClass().getSimpleName());
            return false;
        }
    }

    private static String fill(String template, String link, int days) {
        return template.replace("{link}", link).replace("{days}", Integer.toString(days));
    }
}
