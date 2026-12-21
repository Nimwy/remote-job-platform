package com.remotejobplatform.jobservice.chat;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ChatStreamConfig {

    @Bean(name = "chatStreamExecutor", destroyMethod = "shutdown")
    public ExecutorService chatStreamExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    @Bean(name = "chatStreamScheduler", destroyMethod = "shutdown")
    public ScheduledExecutorService chatStreamScheduler() {
        AtomicInteger index = new AtomicInteger();
        return Executors.newScheduledThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "chat-stream-heartbeat-" + index.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }
}
