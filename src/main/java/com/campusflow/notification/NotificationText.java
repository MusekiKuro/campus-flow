package com.campusflow.notification;

final class NotificationText {

    private NotificationText() {}

    static String title(NotificationType type, String locale) {
        return switch (locale) {
            case "ru" -> switch (type) {
                case MENTOR_ASSIGNED -> "Назначен новый наставник";
                case MENTOR_ASSIGNMENT_ENDED -> "Назначение наставника завершено";
                case TASK_ASSIGNED -> "Назначена новая задача";
                case PROJECT_APPROVED -> "Проект одобрен";
                case PROJECT_REJECTED -> "Проект отклонён";
                case NEW_FEEDBACK -> "Получен отзыв наставника";
                case EVALUATION_RECEIVED -> "Итоговая оценка готова";
                case DEADLINE_APPROACHING -> "Приближается срок";
                case JOIN_REQUEST -> "Новая заявка в команду";
                case INVITATION -> "Приглашение в команду";
                case MEMBERSHIP_DECIDED -> "Ответ по заявке на вступление";
                case CONSULTATION_BOOKED -> "Запись на консультацию";
                case CONSULTATION_CANCELLED -> "Запись на консультацию отменена";
            };
            case "kk" -> switch (type) {
                case MENTOR_ASSIGNED -> "Жаңа жетекші тағайындалды";
                case MENTOR_ASSIGNMENT_ENDED -> "Жетекшінің тағайындалуы аяқталды";
                case TASK_ASSIGNED -> "Жаңа тапсырма тағайындалды";
                case PROJECT_APPROVED -> "Жоба мақұлданды";
                case PROJECT_REJECTED -> "Қабылданбаған жоба";
                case NEW_FEEDBACK -> "Жетекшіден пікір келді";
                case EVALUATION_RECEIVED -> "Қорытынды баға дайын";
                case DEADLINE_APPROACHING -> "Мерзімі жақындап келеді";
                case JOIN_REQUEST -> "Командаға жаңа өтінім";
                case INVITATION -> "Командаға шақыру";
                case MEMBERSHIP_DECIDED -> "Қосылу өтініміне жауап";
                case CONSULTATION_BOOKED -> "Кеңеске жазылу";
                case CONSULTATION_CANCELLED -> "Кеңеске жазылу бас тартылды";
            };
            default -> switch (type) {
                case MENTOR_ASSIGNED -> "A new mentor was assigned";
                case MENTOR_ASSIGNMENT_ENDED -> "The mentor assignment has ended";
                case TASK_ASSIGNED -> "A new task was assigned";
                case PROJECT_APPROVED -> "Project approved";
                case PROJECT_REJECTED -> "Project rejected";
                case NEW_FEEDBACK -> "Mentor feedback received";
                case EVALUATION_RECEIVED -> "Final evaluation is ready";
                case DEADLINE_APPROACHING -> "A deadline is approaching";
                case JOIN_REQUEST -> "New team membership request";
                case INVITATION -> "Team invitation";
                case MEMBERSHIP_DECIDED -> "Membership request update";
                case CONSULTATION_BOOKED -> "Consultation slot booked";
                case CONSULTATION_CANCELLED -> "Consultation slot cancelled";
            };
        };
    }

    static String body(NotificationType type, String locale, String reason) {
        String body = switch (locale) {
            case "ru" -> switch (type) {
                case MENTOR_ASSIGNED -> "К проекту назначен наставник.";
                case MENTOR_ASSIGNMENT_ENDED -> "Ваше назначение наставником завершено.";
                case TASK_ASSIGNED -> "Вам назначена задача проекта.";
                case PROJECT_APPROVED -> "Проект прошёл первичную проверку.";
                case PROJECT_REJECTED -> "Проект возвращён с причиной: " + safeReason(reason);
                case NEW_FEEDBACK -> "Наставник оставил новый отзыв по проекту.";
                case EVALUATION_RECEIVED -> "Итоговая оценка проекта доступна.";
                case DEADLINE_APPROACHING -> "Скоро наступит установленный срок.";
                case JOIN_REQUEST -> "Студент отправил заявку на вступление в команду.";
                case INVITATION -> "Вам отправили приглашение вступить в команду.";
                case MEMBERSHIP_DECIDED -> membershipDecision(reason, "Заявка на вступление принята.", "Заявка на вступление отклонена.");
                case CONSULTATION_BOOKED -> "Команда записалась на слот консультации или предзащиты.";
                case CONSULTATION_CANCELLED -> "Запись на консультацию или предзащиту отменена.";
            };
            case "kk" -> switch (type) {
                case MENTOR_ASSIGNED -> "Жобаға жетекші тағайындалды.";
                case MENTOR_ASSIGNMENT_ENDED -> "Сіздің жетекші ретіндегі тағайындалуыңыз аяқталды.";
                case TASK_ASSIGNED -> "Сізге жоба тапсырмасы тағайындалды.";
                case PROJECT_APPROVED -> "Жоба бастапқы тексеруден өтті.";
                case PROJECT_REJECTED -> "Жоба мына себеппен қайтарылды: " + safeReason(reason);
                case NEW_FEEDBACK -> "Жоба бойынша жетекшіден жаңа пікір бар.";
                case EVALUATION_RECEIVED -> "Жобаның қорытынды бағасы қолжетімді.";
                case DEADLINE_APPROACHING -> "Белгіленген мерзім жақындап келеді.";
                case JOIN_REQUEST -> "Студент командаға қосылуға өтінім жіберді.";
                case INVITATION -> "Сізге командаға қосылуға шақыру жіберілді.";
                case MEMBERSHIP_DECIDED -> membershipDecision(
                    reason,
                    "Командаға қосылу өтінімі қабылданды.",
                    "Командаға қосылу өтінімі қабылданбады."
                );
                case CONSULTATION_BOOKED -> "Команда кеңес немесе алдын ала қорғау слотына жазылды.";
                case CONSULTATION_CANCELLED -> "Кеңеске немесе алдын ала қорғауға жазылу бас тартылды.";
            };
            default -> switch (type) {
                case MENTOR_ASSIGNED -> "A mentor was assigned to the project.";
                case MENTOR_ASSIGNMENT_ENDED -> "Your mentor assignment has ended.";
                case TASK_ASSIGNED -> "A project task was assigned to you.";
                case PROJECT_APPROVED -> "The project passed its initial review.";
                case PROJECT_REJECTED -> "The project was returned with this reason: " + safeReason(reason);
                case NEW_FEEDBACK -> "The mentor left new project feedback.";
                case EVALUATION_RECEIVED -> "The project's final evaluation is available.";
                case DEADLINE_APPROACHING -> "An item is approaching its deadline.";
                case JOIN_REQUEST -> "A student requested to join the team.";
                case INVITATION -> "You received an invitation to join a team.";
                case MEMBERSHIP_DECIDED -> membershipDecision(
                    reason,
                    "The membership request was accepted.",
                    "The membership request was declined."
                );
                case CONSULTATION_BOOKED -> "A team booked a consultation or pre-defense slot.";
                case CONSULTATION_CANCELLED -> "A consultation or pre-defense booking was cancelled.";
            };
        };
        return body;
    }

    static String locale(String stored) {
        if (stored == null) return "kk";
        String normalized = stored.toLowerCase(java.util.Locale.ROOT);
        if (normalized.startsWith("ru")) return "ru";
        if (normalized.startsWith("en")) return "en";
        return "kk";
    }

    private static String safeReason(String reason) {
        return reason == null || reason.isBlank() ? "" : reason;
    }

    private static String membershipDecision(String status, String accepted, String rejected) {
        return "ACCEPTED".equals(status) ? accepted : rejected;
    }
}
