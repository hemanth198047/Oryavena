package com.oryavena.identity;

import com.oryavena.common.ApiException;

import java.util.Locale;

public final class Contacts {
    private Contacts() {
    }

    /** Lower-cased email, or E.164 mobile number. Ten-digit numbers are treated as Indian. */
    public static String normalize(String raw) {
        String v = raw == null ? "" : raw.trim();
        if (v.contains("@")) {
            if (v.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$") && v.length() <= 200) {
                return v.toLowerCase(Locale.ROOT);
            }
        } else {
            String digits = v.replaceAll("[\\s()-]", "");
            if (digits.matches("^[6-9]\\d{9}$")) {
                return "+91" + digits;
            }
            if (digits.matches("^\\+[1-9]\\d{7,14}$")) {
                return digits;
            }
        }
        throw ApiException.badRequest("CONTACT_INVALID", "Enter a valid email address or mobile number.");
    }
}
