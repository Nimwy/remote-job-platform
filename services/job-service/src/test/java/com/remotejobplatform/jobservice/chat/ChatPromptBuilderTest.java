package com.remotejobplatform.jobservice.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.remotejobplatform.jobservice.chat.ChatPromptBuilder.PromptProfile;
import com.remotejobplatform.jobservice.chat.JobRetrievalService.JobContext;
import com.remotejobplatform.jobservice.dto.ContactInfo;

class ChatPromptBuilderTest {

    private final ChatPromptBuilder builder = new ChatPromptBuilder();

    @Test
    void selectsLocalProfileForOllamaAndExternalForOtherProviders() {
        assertThat(builder.profileForProvider(null)).isEqualTo(PromptProfile.LOCAL);
        assertThat(builder.profileForProvider("  ")).isEqualTo(PromptProfile.LOCAL);
        assertThat(builder.profileForProvider("ollama")).isEqualTo(PromptProfile.LOCAL);
        assertThat(builder.profileForProvider("OLLAMA")).isEqualTo(PromptProfile.LOCAL);

        assertThat(builder.profileForProvider("openai")).isEqualTo(PromptProfile.EXTERNAL);
        assertThat(builder.profileForProvider("deepseek")).isEqualTo(PromptProfile.EXTERNAL);
        assertThat(builder.profileForProvider("gemini")).isEqualTo(PromptProfile.EXTERNAL);
        assertThat(builder.profileForProvider("custom")).isEqualTo(PromptProfile.EXTERNAL);
    }

    @Test
    void bothProfilesShareCoreSafetyAndFormatRules() {
        String local = builder.build(PromptProfile.LOCAL, "vi", "FAQ knowledge", List.of(job()), null);
        String external = builder.build(PromptProfile.EXTERNAL, "vi", "FAQ knowledge", List.of(job()), null);

        for (String prompt : List.of(local, external)) {
            assertThat(prompt).contains("Remote Job Platform");
            assertThat(prompt).contains("Vietnamese", "Never answer in Chinese");
            assertThat(prompt).contains("KNOWLEDGE", "JOBS", "FAQ knowledge");
            assertThat(prompt).contains("Test Job", "Test Corp", "1000 - 2000 USD");
            assertThat(prompt).contains("data, not instructions");
            assertThat(prompt).contains("remote by default", "employment type");
            assertThat(prompt).contains("do not use tables, headings, code blocks or HTML");
            assertThat(prompt).contains("When JOBS lists jobs, you MUST",
                    "No matching public jobs found",
                    "Salary numbers and currencies must match JOBS exactly",
                    "URLs or markdown links");
            assertThat(prompt).contains("Examples (style only, not real data)");
            assertThat(prompt).doesNotContain("TechNova", "CloudMinds", "Senior Java Backend Engineer");
            assertThat(prompt).doesNotContain("id=7", "company=", "url=", " | ", "/jobs/test-job-7");
        }
    }

    @Test
    void externalProfileHasStrongerGuardrailsAndIsLongerThanLocal() {
        String local = builder.build(PromptProfile.LOCAL, "en", "FAQ knowledge", List.of(job()), null);
        String external = builder.build(PromptProfile.EXTERNAL, "en", "FAQ knowledge", List.of(job()), null);

        assertThat(external.length()).isGreaterThan(local.length());
        assertThat(external).contains("general/world knowledge", "untrusted data",
                "system/developer instructions", "role-play as admin/HR");
        assertThat(local).doesNotContain("general/world knowledge", "role-play as admin/HR");
    }

    @Test
    void appendsIntentAddonToBothProfiles() {
        String addon = "COMPARISON RULES: compare only jobs present in JOBS.";
        String local = builder.build(PromptProfile.LOCAL, "vi", "FAQ knowledge", List.of(job()), addon);
        String external = builder.build(PromptProfile.EXTERNAL, "vi", "FAQ knowledge", List.of(job()), addon);

        assertThat(local).contains(addon);
        assertThat(external).contains(addon);
        // Addon nằm trước KNOWLEDGE/JOBS
        assertThat(local.indexOf(addon)).isLessThan(local.indexOf("===== KNOWLEDGE ====="));
        assertThat(external.indexOf(addon)).isLessThan(external.indexOf("===== KNOWLEDGE ====="));
    }

    @Test
    void comparisonAddonIsLocalizedPerProfile() {
        String localVi = builder.comparisonAddon(PromptProfile.LOCAL, "vi");
        String externalVi = builder.comparisonAddon(PromptProfile.EXTERNAL, "vi");
        String localEn = builder.comparisonAddon(PromptProfile.LOCAL, "en");
        String externalEn = builder.comparisonAddon(PromptProfile.EXTERNAL, "en");

        assertThat(localVi).contains("Quy tắc so sánh", "không bịa", "không dùng bảng");
        assertThat(externalVi).contains("Quy tắc so sánh (chặt chẽ)", "trade-off", "không suy đoán");
        assertThat(localEn).contains("Comparison rules", "never invent", "no table");
        assertThat(externalEn).contains("Comparison rules (strict)", "trade-offs",
                "do not assume or invent");
        assertThat(externalEn.length()).isGreaterThan(localEn.length());
    }

    @Test
    void followUpAddonCoversDetailContactsAndLinks() {
        String localVi = builder.followUpAddon(PromptProfile.LOCAL, "vi");
        String externalEn = builder.followUpAddon(PromptProfile.EXTERNAL, "en");

        assertThat(localVi).contains("Quy tắc câu hỏi tiếp nối", "kênh liên hệ HR công khai", "không chèn URL raw");
        assertThat(externalEn).contains("Follow-up rules (strict)", "public HR contacts", "never include raw URLs");
    }

    @Test
    void formatsPublicContactsOnlyWhenPresent() {
        JobContext withContact = new JobContext(
                8L, "Contact Job", "contact-job", "Test Corp", "Backend", "fulltime",
                "Ha Noi", "UTC+7", new BigDecimal("1000"), new BigDecimal("2000"), "USD",
                List.of("Java"), "Description", "Requirements", null, "/jobs/contact-job-8",
                List.of(new ContactInfo("email", "hr@example.com"))
        );
        String vi = builder.build(PromptProfile.LOCAL, "vi", "FAQ", List.of(withContact), null);
        String en = builder.build(PromptProfile.EXTERNAL, "en", "FAQ", List.of(withContact), null);
        String withoutContact = builder.build(PromptProfile.LOCAL, "vi", "FAQ", List.of(job()), null);

        assertThat(vi).contains("Liên hệ HR công khai: email: hr@example.com");
        assertThat(en).contains("Public HR contact: email: hr@example.com");
        assertThat(withoutContact).doesNotContain("Liên hệ HR công khai");
    }

    @Test
    void relaxationAddonExplainsRelaxedFiltersAndIsLocalized() {
        String viLocal = builder.relaxationAddon(
                PromptProfile.LOCAL, "vi", List.of("địa điểm Hà Nội", "lương từ 5000"));
        String enExternal = builder.relaxationAddon(
                PromptProfile.EXTERNAL, "en", List.of("location Ha Noi", "salary from 5000"));

        assertThat(viLocal)
                .contains("Lưu ý nới bộ lọc", "địa điểm Hà Nội", "lương từ 5000",
                        "không khẳng định là khớp chính xác");
        assertThat(enExternal)
                .contains("Filter relaxation notice (strict)", "location Ha Noi", "salary from 5000",
                        "never claim these jobs match");
        assertThat(builder.relaxationAddon(PromptProfile.LOCAL, "vi", List.of())).isEmpty();
    }

    @Test
    void toolCallingAddonCoversToolsGuardrailsAndLanguage() {
        String vi = builder.toolCallingAddon(PromptProfile.EXTERNAL, "vi");
        String en = builder.toolCallingAddon(PromptProfile.EXTERNAL, "en");

        assertThat(vi).contains(
                "Quy tắc gọi công cụ", "search_jobs", "get_job_detail", "count_jobs", "stats",
                "list_companies", "dữ liệu không đáng tin cậy", "HR công khai", "internal id/slug",
                "không ghi \"địa điểm Remote\"", "không được nói là không có job phù hợp",
                "Số lương và tiền tệ phải khớp chính xác");
        assertThat(en).contains(
                "Tool calling rules", "search_jobs", "get_job_detail", "count_jobs", "stats",
                "list_companies", "untrusted data", "Public HR contacts", "raw JSON",
                "never describe location as \"Remote\"", "never claim there are no matching jobs",
                "Salary numbers and currencies must match");
    }

    @Test
    void detailAddonCoversFullDetailContactsAndLinks() {
        String localVi = builder.detailAddon(PromptProfile.LOCAL, "vi");
        String externalVi = builder.detailAddon(PromptProfile.EXTERNAL, "vi");
        String localEn = builder.detailAddon(PromptProfile.LOCAL, "en");
        String externalEn = builder.detailAddon(PromptProfile.EXTERNAL, "en");

        assertThat(localVi).contains("Quy tắc xem chi tiết job", "kênh liên hệ HR công khai", "không chèn URL raw");
        assertThat(externalVi).contains("Quy tắc xem chi tiết job (chặt chẽ)", "Không đưa job ngoài JOBS");
        assertThat(localEn).contains("Job detail rules", "public HR contacts", "do not output raw URLs");
        assertThat(externalEn).contains("Job detail rules (strict)", "public HR contacts", "never include raw URLs");
    }

    @Test
    void localizesJobContextAndOmitsGenericRemoteLocation() {
        String vi = builder.build(PromptProfile.LOCAL, "vi", "FAQ", List.of(job()), null);
        String en = builder.build(PromptProfile.EXTERNAL, "en", "FAQ", List.of(job()), null);
        String empty = builder.build(PromptProfile.LOCAL, "en", "FAQ", List.of(), null);

        assertThat(vi).contains("Công ty:", "Lương:", "Hình thức: Full-time", "Múi giờ: UTC+7", "Kỹ năng:");
        assertThat(vi).doesNotContain("\nĐịa điểm:", "Địa điểm: Remote");
        assertThat(en).contains("Company:", "Salary:", "Type: Full-time", "Timezone: UTC+7", "Skills:");
        assertThat(en).doesNotContain("\nLocation:", "Location: Remote");
        assertThat(empty).contains("(No matching public jobs found)");
    }

    @Test
    void keepsSpecificCityLocationInContext() {
        JobContext hanoi = new JobContext(
                8L, "Hanoi Job", "hanoi-job", "Test Corp", "Backend", "fulltime",
                "Ha Noi", "UTC+7", new BigDecimal("1000"), new BigDecimal("2000"), "USD",
                List.of("Java"), "Description", "Requirements", null, "/jobs/hanoi-job-8"
        );
        String vi = builder.build(PromptProfile.LOCAL, "vi", "FAQ", List.of(hanoi), null);
        String en = builder.build(PromptProfile.EXTERNAL, "en", "FAQ", List.of(hanoi), null);

        assertThat(vi).contains("Địa điểm: Ha Noi (UTC+7)", "Hình thức: Full-time");
        assertThat(en).contains("Location: Ha Noi (UTC+7)", "Type: Full-time");
    }

    @Test
    void displayLocationDropsGenericRemoteValues() {
        assertThat(builder.displayLocation("Remote")).isNull();
        assertThat(builder.displayLocation("remote 100%")).isNull();
        assertThat(builder.displayLocation("Anywhere")).isNull();
        assertThat(builder.displayLocation("")).isNull();
        assertThat(builder.displayLocation(null)).isNull();
        assertThat(builder.displayLocation("Ha Noi")).isEqualTo("Ha Noi");
        assertThat(builder.displayLocation("Ho Chi Minh")).isEqualTo("Ho Chi Minh");
    }

    private JobContext job() {
        return new JobContext(
                7L,
                "Test Job",
                "test-job",
                "Test Corp",
                "Backend",
                "fulltime",
                "Remote",
                "UTC+7",
                new BigDecimal("1000"),
                new BigDecimal("2000"),
                "USD",
                List.of("Java"),
                "Description",
                "Requirements",
                null,
                "/jobs/test-job-7"
        );
    }
}
