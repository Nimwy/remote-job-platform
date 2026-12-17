package com.remotejobplatform.jobservice.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.remotejobplatform.jobservice.entity.ChatSettingsEntity;

public interface ChatSettingsRepository extends JpaRepository<ChatSettingsEntity, Integer> {
}
