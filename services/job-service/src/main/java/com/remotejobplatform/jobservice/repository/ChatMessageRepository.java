package com.remotejobplatform.jobservice.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.remotejobplatform.jobservice.entity.ChatMessageEntity;

public interface ChatMessageRepository extends JpaRepository<ChatMessageEntity, Long> {

    List<ChatMessageEntity> findByConversationIdOrderByIdAsc(UUID conversationId);

    List<ChatMessageEntity> findByConversationIdInOrderByConversationIdAscIdAsc(Collection<UUID> conversationIds);

    long countByConversationId(UUID conversationId);

    @Modifying
    @Query("delete from ChatMessageEntity m where m.conversationId = :conversationId")
    int deleteByConversationId(@Param("conversationId") UUID conversationId);
}
