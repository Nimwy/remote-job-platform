package com.remotejobplatform.jobservice.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class ChatQueryAnalyzerTest {

    @Test
    void normalizesVietnameseDiacriticsAndPunctuation() {
        assertThat(ChatQueryAnalyzer.normalizeKey("Hà Nội")).isEqualTo("ha noi");
        assertThat(ChatQueryAnalyzer.normalizeKey("  Đà Nẵng! ")).isEqualTo("da nang");
        assertThat(ChatQueryAnalyzer.normalizeKey("C# / .NET")).isEqualTo("csharp net");
        assertThat(ChatQueryAnalyzer.normalizeKey("C++")).isEqualTo("cplusplus");
        assertThat(ChatQueryAnalyzer.normalizeKey(null)).isEmpty();
    }

    @Test
    void detectsComparisonIntentViAndEn() {
        assertThat(ChatQueryAnalyzer.isComparison("So sánh Senior Java Backend Engineer và Java Spring Boot Developer")).isTrue();
        assertThat(ChatQueryAnalyzer.isComparison("job Java hay Python lương cao hơn?")).isTrue();
        assertThat(ChatQueryAnalyzer.isComparison("Compare React Frontend Engineer vs Frontend TypeScript Developer")).isTrue();
        assertThat(ChatQueryAnalyzer.isComparison("Cái nào tốt hơn: job Java và Python")).isTrue();
        assertThat(ChatQueryAnalyzer.isComparison("Which is better: Java or Python?")).isTrue();
        assertThat(ChatQueryAnalyzer.isComparison("Tìm việc Java remote")).isFalse();
        assertThat(ChatQueryAnalyzer.isComparison("vậy job java nào lương cao nhất")).isFalse();
    }

    @Test
    void splitsComparisonSides() {
        assertThat(ChatQueryAnalyzer.comparisonSides(
                "So sánh Senior Java Backend Engineer và Java Spring Boot Developer"))
                .containsExactly("senior java backend engineer", "java spring boot developer");
        assertThat(ChatQueryAnalyzer.comparisonSides(
                "Compare React Frontend Engineer vs Frontend TypeScript Developer"))
                .containsExactly("react frontend engineer", "frontend typescript developer");
        assertThat(ChatQueryAnalyzer.comparisonSides("So sánh job Java và job Python"))
                .containsExactly("job java", "job python");
        assertThat(ChatQueryAnalyzer.comparisonSides("So sánh job Java với job Python"))
                .containsExactly("job java", "job python");
    }

    @Test
    void detectsFollowUpReferencesAndOrdinals() {
        assertThat(ChatQueryAnalyzer.isFollowUpReference("job đó yêu cầu gì?")).isTrue();
        assertThat(ChatQueryAnalyzer.isFollowUpReference("vị trí đầu tiên lương bao nhiêu")).isTrue();
        assertThat(ChatQueryAnalyzer.isFollowUpReference("cho tôi link job thứ 2")).isTrue();
        assertThat(ChatQueryAnalyzer.isFollowUpReference("what are the requirements of that job?")).isTrue();
        assertThat(ChatQueryAnalyzer.isFollowUpReference("the second job sounds good")).isTrue();
        assertThat(ChatQueryAnalyzer.isFollowUpReference("job thứ 5 lương bao nhiêu?")).isTrue();
        assertThat(ChatQueryAnalyzer.isFollowUpReference("job số 3 yêu cầu gì?")).isTrue();
        assertThat(ChatQueryAnalyzer.isFollowUpReference("job thứ 10 có gì?")).isTrue();
        assertThat(ChatQueryAnalyzer.isFollowUpReference("the tenth job requirements?")).isTrue();
        assertThat(ChatQueryAnalyzer.isFollowUpReference("lương của nó thế nào?")).isTrue();
        assertThat(ChatQueryAnalyzer.isFollowUpReference("Tìm việc Java remote")).isFalse();
        assertThat(ChatQueryAnalyzer.isFollowUpReference("So sánh job Java và job Python")).isFalse();

        assertThat(ChatQueryAnalyzer.referenceOrdinal("job đầu tiên yêu cầu gì?")).isZero();
        assertThat(ChatQueryAnalyzer.referenceOrdinal("cho tôi link job thứ 2")).isEqualTo(1);
        assertThat(ChatQueryAnalyzer.referenceOrdinal("the third job please")).isEqualTo(2);
        assertThat(ChatQueryAnalyzer.referenceOrdinal("job thứ 5 lương bao nhiêu?")).isEqualTo(4);
        assertThat(ChatQueryAnalyzer.referenceOrdinal("job số 3 yêu cầu gì?")).isEqualTo(2);
        assertThat(ChatQueryAnalyzer.referenceOrdinal("job thứ 10 có gì?")).isEqualTo(9);
        assertThat(ChatQueryAnalyzer.referenceOrdinal("the tenth job requirements?")).isEqualTo(9);
        assertThat(ChatQueryAnalyzer.referenceOrdinal("job đó yêu cầu gì?")).isNull();
    }

    @Test
    void containsPhraseMatchesWholeWordsOnly() {
        assertThat(ChatQueryAnalyzer.containsPhrase("tim viec java remote", "java")).isTrue();
        assertThat(ChatQueryAnalyzer.containsPhrase("find javascript jobs", "java")).isFalse();
        assertThat(ChatQueryAnalyzer.containsPhrase("ha noi remote", "ha noi")).isTrue();
        assertThat(ChatQueryAnalyzer.containsPhrase("", "java")).isFalse();
    }
}
