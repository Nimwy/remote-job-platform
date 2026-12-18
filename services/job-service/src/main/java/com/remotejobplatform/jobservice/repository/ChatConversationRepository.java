package com.remotejobplatform.jobservice.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.remotejobplatform.jobservice.entity.ChatConversationEntity;

public interface ChatConversationRepository extends JpaRepository<ChatConversationEntity, UUID> {
}
