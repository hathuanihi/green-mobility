package com.greenmobility.modules.copilot.repository;

import com.greenmobility.modules.copilot.entity.CopilotMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface CopilotMessageRepository extends JpaRepository<CopilotMessage, UUID> {
    List<CopilotMessage> findBySessionIdOrderByCreatedAtAsc(UUID sessionId);
}
