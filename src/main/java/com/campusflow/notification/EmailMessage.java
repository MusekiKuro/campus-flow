package com.campusflow.notification;

public record EmailMessage(String recipientAddress, String locale, String subject, String textBody, String htmlBody) {

    public EmailMessage {
        recipientAddress = required(recipientAddress, "Recipient address");
        subject = required(subject, "Email subject");
        locale = NotificationText.locale(locale);
        textBody = textBody == null ? "" : textBody;
        htmlBody = htmlBody == null ? "" : htmlBody;
        if (textBody.isBlank() && htmlBody.isBlank()) throw new IllegalArgumentException("Email body is required");
    }

    private static String required(String value, String label) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(label + " is required");
        return value;
    }
}
