package com.example.campaign.delivery;

public final class TemplateRenderer {

    private TemplateRenderer() {
    }

    public static String render(String template, String recipientId, String email, String phone) {
        return template
                .replace("{{recipientId}}", nullToEmpty(recipientId))
                .replace("{{email}}", nullToEmpty(email))
                .replace("{{phone}}", nullToEmpty(phone));
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
