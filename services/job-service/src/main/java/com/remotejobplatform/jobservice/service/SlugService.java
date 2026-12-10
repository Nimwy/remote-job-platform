package com.remotejobplatform.jobservice.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;

import org.springframework.stereotype.Component;

@Component
public class SlugService {

    public String slugify(String input) {
        if (input == null) {
            return "";
        }

        String normalized = Normalizer.normalize(input.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replace('đ', 'd')
                .replaceAll("[^a-z0-9]+", "-");

        return normalized.replaceAll("^-+|-+$", "");
    }

    public String uniqueSlug(String base, Set<String> existing) {
        String slug = base.isBlank() ? "job" : base;
        if (!existing.contains(slug)) {
            return slug;
        }

        int counter = 2;
        while (existing.contains(slug + "-" + counter)) {
            counter++;
        }
        return slug + "-" + counter;
    }
}
