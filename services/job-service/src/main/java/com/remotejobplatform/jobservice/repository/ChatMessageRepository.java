package com.remotejobplatform.jobservice.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.remotejobplatform.jobservice.entity.ChatMessageEntity;

public interface ChatMessageRepository extends JpaRepository<ChatMessageEntity, Long> {

    List<ChatMessageEntity> findByConversationIdOrderByIdAsc(UUID conversationId);

    long countByConversationId(UUID conversationId);
}
