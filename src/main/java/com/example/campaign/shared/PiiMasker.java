package com.example.campaign.shared;

public final class PiiMasker {

    private PiiMasker() {
    }

    public static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return email;
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }

    public static String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return phone;
        }
        if (phone.length() <= 7) {
            return "***";
        }
        int keepStart = phone.startsWith("+") ? 4 : 3;
        return phone.substring(0, keepStart) + "*".repeat(phone.length() - keepStart - 3)
                + phone.substring(phone.length() - 3);
    }

    public static String maskAddress(String address) {
        if (address == null) {
            return null;
        }
        return address.contains("@") ? maskEmail(address) : maskPhone(address);
    }
}
