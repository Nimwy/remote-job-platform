package com.remotejobplatform.jobservice.chat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

@Service
public class KnowledgeService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeService.class);

    private final String knowledge;

    public KnowledgeService(@Value("classpath:chat/knowledge.md") Resource resource) {
        this.knowledge = read(resource);
    }

    public String knowledge() {
        return knowledge;
    }

    private String read(Resource resource) {
        try (var stream = resource.getInputStream()) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).trim();
        } catch (IOException ex) {
            log.warn("Cannot read chat knowledge file: {}", ex.getMessage());
            return "";
        }
    }
}
