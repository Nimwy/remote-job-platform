package com.remotejobplatform.jobservice.chat;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Chuẩn hoá câu hỏi và nhận diện intent so sánh (vi/en) cho retrieval.
 */
public final class ChatQueryAnalyzer {

    private static final Pattern COMPARISON_CONNECTOR = Pattern.compile(
            "\\s+(?:versus|vs|so voi|voi|hay|hoac|or|va|and)\\s+");

    private static final List<String> FOLLOW_UP_PHRASES = List.of(
            " job do ", " cong viec do ", " vi tri do ", " tin do ",
            " job nay ", " vi tri nay ", " tin nay ",
            " job tren ", " vi tri tren ",
            " job dau tien ", " vi tri dau tien ", " tin dau tien ",
            " job thu hai ", " job thu 2 ", " vi tri thu hai ", " vi tri thu 2 ",
            " job thu ba ", " job thu 3 ", " vi tri thu ba ", " vi tri thu 3 ",
            " job thu tu ", " job thu 4 ", " vi tri thu tu ", " vi tri thu 4 ",
            " job thu nam ", " job thu 5 ", " vi tri thu nam ", " vi tri thu 5 ",
            " job thu sau ", " job thu 6 ", " job thu bay ", " job thu 7 ",
            " job thu tam ", " job thu 8 ", " job thu chin ", " job thu 9 ",
            " job thu muoi ", " job thu 10 ",
            " vi tri thu sau ", " vi tri thu 6 ", " vi tri thu bay ", " vi tri thu 7 ",
            " vi tri thu tam ", " vi tri thu 8 ", " vi tri thu chin ", " vi tri thu 9 ",
            " vi tri thu muoi ", " vi tri thu 10 ",
            " job so 1 ", " job so 2 ", " job so 3 ", " job so 4 ", " job so 5 ",
            " job so 6 ", " job so 7 ", " job so 8 ", " job so 9 ", " job so 10 ",
            " vi tri so 1 ", " vi tri so 2 ", " vi tri so 3 ", " vi tri so 4 ", " vi tri so 5 ",
            " vi tri so 6 ", " vi tri so 7 ", " vi tri so 8 ", " vi tri so 9 ", " vi tri so 10 ",
            " cai dau tien ", " cai thu hai ", " cai thu 2 ",
            " cai thu ba ", " cai thu 3 ", " cai thu tu ", " cai thu 4 ",
            " cai thu nam ", " cai thu 5 ", " cua no ",
            " that job ", " this job ", " that position ", " this position ",
            " the first one ", " the first job ", " the first position ",
            " the second one ", " the second job ", " the second position ",
            " the third one ", " the third job ", " the third position ",
            " the fourth one ", " the fourth job ", " the fourth position ",
            " the fifth one ", " the fifth job ", " the fifth position ",
            " the sixth one ", " the sixth job ", " the sixth position ",
            " the seventh one ", " the seventh job ", " the seventh position ",
            " the eighth one ", " the eighth job ", " the eighth position ",
            " the ninth one ", " the ninth job ", " the ninth position ",
            " the tenth one ", " the tenth job ", " the tenth position ",
            " link job do ", " link cua job do ", " link job nay ",
            " link that job ", " link to that job ", " link for that job ");

    private static final List<String> COMPARISON_PHRASES = List.of(
            " so sanh ", " so sanh giua ", " so voi ", " khac nhau ", " khac gi ",
            " giong nhau ", " cai nao tot hon ", " cai nao hon ", " nen chon ", " hon kem ",
            " compare ", " comparing ", " comparison ", " vs ", " versus ",
            " difference ", " differences ", " which is better ", " better than ", " hay "
    );

    private ChatQueryAnalyzer() {
    }

    /** Lowercase, bỏ dấu tiếng Việt, thay ký tự không phải chữ/số bằng khoảng trắng. */
    public static String normalizeKey(String value) {
        if (value == null) {
            return "";
        }
        String lower = value.toLowerCase(Locale.ROOT)
                .replace("c++", "cplusplus")
                .replace("c#", "csharp")
                .replace('đ', 'd');
        String decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
        return decomposed
                .replaceAll("[^a-z0-9]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    public static boolean isComparison(String message) {
        String key = normalizeKey(message);
        if (key.isBlank()) {
            return false;
        }
        String padded = " " + key + " ";
        for (String phrase : COMPARISON_PHRASES) {
            if (padded.contains(phrase)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tách câu so sánh thành các phía để retrieval riêng.
     * Ví dụ: "So sánh job Java và job Python" -> ["job java", "job python"].
     */
    public static List<String> comparisonSides(String message) {
        String key = normalizeKey(message);
        if (key.isBlank()) {
            return List.of();
        }
        String stripped = key.replaceFirst(
                "^(?:so sanh giua|so sanh|compare|comparing|comparison)\\s+", "");
        return Arrays.stream(COMPARISON_CONNECTOR.split(stripped))
                .map(String::trim)
                .filter(side -> !side.isBlank())
                .limit(4)
                .toList();
    }

    /** Người dùng đang hỏi tiếp về job đã được assistant nhắc trong hội thoại. */
    public static boolean isFollowUpReference(String message) {
        String key = normalizeKey(message);
        if (key.isBlank()) {
            return false;
        }
        String padded = " " + key + " ";
        for (String phrase : FOLLOW_UP_PHRASES) {
            if (padded.contains(phrase)) {
                return true;
            }
        }
        return false;
    }

    /** Trả về index 0-based nếu user nói "job đầu tiên/thứ 2/...", null nếu không chỉ định. */
    public static Integer referenceOrdinal(String message) {
        String key = normalizeKey(message);
        if (key.isBlank()) {
            return null;
        }
        String padded = " " + key + " ";
        if (containsAny(padded, " dau tien ", " thu nhat ", " thu 1 ", " cai thu nhat ",
                " so 1 ", " number 1 ", " first ", " 1st ")) {
            return 0;
        }
        if (containsAny(padded, " thu hai ", " thu 2 ", " so 2 ", " number 2 ",
                " second ", " 2nd ")) {
            return 1;
        }
        if (containsAny(padded, " thu ba ", " thu 3 ", " so 3 ", " number 3 ",
                " third ", " 3rd ")) {
            return 2;
        }
        if (containsAny(padded, " thu tu ", " thu 4 ", " so 4 ", " number 4 ",
                " fourth ", " 4th ")) {
            return 3;
        }
        if (containsAny(padded, " thu nam ", " thu 5 ", " so 5 ", " number 5 ",
                " fifth ", " 5th ")) {
            return 4;
        }
        if (containsAny(padded, " thu sau ", " thu 6 ", " so 6 ", " number 6 ",
                " sixth ", " 6th ")) {
            return 5;
        }
        if (containsAny(padded, " thu bay ", " thu 7 ", " so 7 ", " number 7 ",
                " seventh ", " 7th ")) {
            return 6;
        }
        if (containsAny(padded, " thu tam ", " thu 8 ", " so 8 ", " number 8 ",
                " eighth ", " 8th ")) {
            return 7;
        }
        if (containsAny(padded, " thu chin ", " thu 9 ", " so 9 ", " number 9 ",
                " ninth ", " 9th ")) {
            return 8;
        }
        if (containsAny(padded, " thu muoi ", " thu 10 ", " so 10 ", " number 10 ",
                " tenth ", " 10th ")) {
            return 9;
        }
        return null;
    }

    private static boolean containsAny(String padded, String... phrases) {
        for (String phrase : phrases) {
            if (padded.contains(phrase)) {
                return true;
            }
        }
        return false;
    }

    /** Kiểm tra phrase trong key đã normalize, theo biên từ để tránh match một phần từ. */
    public static boolean containsPhrase(String normalizedKey, String normalizedPhrase) {
        if (normalizedKey == null || normalizedPhrase == null
                || normalizedPhrase.isBlank() || normalizedPhrase.length() < 2) {
            return false;
        }
        return (" " + normalizedKey + " ").contains(" " + normalizedPhrase + " ");
    }
}
