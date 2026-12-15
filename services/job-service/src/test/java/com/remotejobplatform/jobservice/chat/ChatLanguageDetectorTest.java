package com.remotejobplatform.jobservice.chat;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ChatLanguageDetectorTest {

    @Test
    void detectsVietnameseWithDiacritics() {
        assertThat(ChatLanguageDetector.detect("Tìm việc Java remote ở Việt Nam", "en")).isEqualTo("vi");
    }

    @Test
    void detectsVietnameseWithoutDiacritics() {
        assertThat(ChatLanguageDetector.detect("tim viec java remote luong cao", "en")).isEqualTo("vi");
    }

    @Test
    void detectsEnglishEvenWhenLocaleIsVietnamese() {
        assertThat(ChatLanguageDetector.detect("Find remote Java jobs with salary above 2000", "vi"))
                .isEqualTo("en");
        assertThat(ChatLanguageDetector.detect("hello, what jobs are available?", "vi"))
                .isEqualTo("en");
    }

    @Test
    void fallsBackToLocaleWhenAmbiguous() {
        assertThat(ChatLanguageDetector.detect("Java", "vi")).isEqualTo("vi");
        assertThat(ChatLanguageDetector.detect("Java", "en")).isEqualTo("en");
        assertThat(ChatLanguageDetector.detect("", "en")).isEqualTo("en");
    }
}
