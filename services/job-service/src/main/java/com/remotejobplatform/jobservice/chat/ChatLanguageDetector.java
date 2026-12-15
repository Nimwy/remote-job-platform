package com.remotejobplatform.jobservice.chat;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Chọn ngôn ngữ trả lời theo chính câu người dùng nhập, không chỉ theo locale UI.
 * Hỗ trợ tiếng Việt (có dấu hoặc không dấu) và tiếng Anh; mơ hồ thì fallback locale.
 */
public final class ChatLanguageDetector {

    private static final Pattern VI_DIACRITICS = Pattern.compile(
            "[àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ]",
            Pattern.CASE_INSENSITIVE);

    private static final Set<String> VI_WORDS = Set.of(
            "xin", "chao", "toi", "khong", "viec", "lam", "tim", "luong",
            "cong", "ty", "giup", "duoc", "bao", "nhieu", "cua", "nhung",
            "tuyen", "dung", "ung", "vien", "dia", "diem", "gio", "ngay", "moi");

    private static final Set<String> EN_WORDS = Set.of(
            "hello", "hi", "hey", "the", "is", "are", "what", "how", "can", "could",
            "please", "help", "find", "job", "jobs", "remote", "salary", "work",
            "developer", "engineer", "company", "contact", "apply", "thanks", "thank",
            "you", "i", "my", "me", "we", "need", "looking", "for", "in", "with",
            "about", "do", "does", "show", "list", "any", "there", "good", "morning",
            "afternoon", "position", "positions", "location", "timezone", "requirements");

    private ChatLanguageDetector() {
    }

    public static String detect(String message, String locale) {
        String fallback = normalizeLocale(locale);
        if (message == null || message.isBlank()) {
            return fallback;
        }

        String lower = message.toLowerCase(Locale.ROOT);
        Set<String> tokens = Set.copyOf(Arrays.stream(lower.split("[^a-z0-9]+"))
                .filter(token -> !token.isBlank())
                .toList());

        boolean hasVietnamese = VI_DIACRITICS.matcher(lower).find()
                || tokens.stream().anyMatch(VI_WORDS::contains);
        if (hasVietnamese) {
            return "vi";
        }

        boolean hasEnglish = tokens.stream().anyMatch(EN_WORDS::contains);
        if (hasEnglish) {
            return "en";
        }
        return fallback;
    }

    private static String normalizeLocale(String locale) {
        return "en".equalsIgnoreCase(locale) ? "en" : "vi";
    }
}
