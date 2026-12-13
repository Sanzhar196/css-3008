package org.narxoz.config;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

public final class AccountCredentials {
    public static final String EMAIL_PATTERN = "[!-~]+";
    public static final int EMAIL_MAX = 254;
    private static final Pattern UPPERCASE = Pattern.compile("\\p{Lu}");
    private static final Pattern LOWERCASE = Pattern.compile("\\p{Ll}");
    private static final Pattern DIGIT = Pattern.compile("\\p{Nd}");
    private static final Pattern SPECIAL = Pattern.compile("[\\p{P}\\p{S}]");

    private AccountCredentials() {}

    public static String normalizeEmail(String email) {
        return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }

    public static String normalizePhone(String phone) {
        if (phone == null) {
            return null;
        }
        String compact = phone.strip().replaceAll("[ ()-]", "");
        if (compact.matches("[78][67][0-9]{9}")) {
            return "+7" + compact.substring(1);
        }
        return compact;
    }

    public static boolean withinBcryptLimit(String password) {
        return password != null && password.length() <= 72
                && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    public static String passwordProblem(String password) {
        if (!withinBcryptLimit(password)) {
            return "password must not exceed 72 UTF-8 bytes";
        }
        if (password.codePointCount(0, password.length()) < 12) {
            return "password must contain at least 12 characters";
        }
        if (!UPPERCASE.matcher(password).find() || !LOWERCASE.matcher(password).find()
                || !DIGIT.matcher(password).find() || !SPECIAL.matcher(password).find()) {
            return "password needs uppercase, lowercase, a digit and a special character";
        }
        return null;
    }
}
