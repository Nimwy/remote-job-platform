package com.remotejobplatform.jobservice.chat;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.chat")
public class ChatProperties {

    private boolean enabled = false;
    private String provider = "ollama";
    private String baseUrl = "http://localhost:11434/v1";
    private String apiKey = "";
    private String model = "qwen2.5:3b";
    private int timeoutMs = 60000;
    private int maxHistory = 9;
    private int maxJobs = 10;
    private int rateLimit = 20;
    private int rateWindowSeconds = 300;
    private boolean toolCallingEnabled = true;
    private int toolMaxRounds = 2;
    private int maxConversationMessages = 100;
    private int streamTimeoutMs = 120000;
    private int streamHeartbeatMs = 10000;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public int getTimeoutMs() {
        return timeoutMs;
    }

    public void setTimeoutMs(int timeoutMs) {
        this.timeoutMs = timeoutMs;
    }

    public int getMaxHistory() {
        return maxHistory;
    }

    public void setMaxHistory(int maxHistory) {
        this.maxHistory = maxHistory;
    }

    public int getMaxJobs() {
        return maxJobs;
    }

    public void setMaxJobs(int maxJobs) {
        this.maxJobs = maxJobs;
    }

    public int getRateLimit() {
        return rateLimit;
    }

    public void setRateLimit(int rateLimit) {
        this.rateLimit = rateLimit;
    }

    public int getRateWindowSeconds() {
        return rateWindowSeconds;
    }

    public void setRateWindowSeconds(int rateWindowSeconds) {
        this.rateWindowSeconds = rateWindowSeconds;
    }

    public boolean isToolCallingEnabled() {
        return toolCallingEnabled;
    }

    public void setToolCallingEnabled(boolean toolCallingEnabled) {
        this.toolCallingEnabled = toolCallingEnabled;
    }

    public int getToolMaxRounds() {
        return toolMaxRounds;
    }

    public void setToolMaxRounds(int toolMaxRounds) {
        this.toolMaxRounds = toolMaxRounds;
    }

    public int getMaxConversationMessages() {
        return maxConversationMessages;
    }

    public void setMaxConversationMessages(int maxConversationMessages) {
        this.maxConversationMessages = maxConversationMessages;
    }

    public int getStreamTimeoutMs() {
        return streamTimeoutMs;
    }

    public void setStreamTimeoutMs(int streamTimeoutMs) {
        this.streamTimeoutMs = streamTimeoutMs;
    }

    public int getStreamHeartbeatMs() {
        return streamHeartbeatMs;
    }

    public void setStreamHeartbeatMs(int streamHeartbeatMs) {
        this.streamHeartbeatMs = streamHeartbeatMs;
    }
}
