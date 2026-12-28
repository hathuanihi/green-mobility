package com.greenmobility.modules.copilot.repository;

import com.greenmobility.modules.copilot.entity.CopilotSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface CopilotSessionRepository extends JpaRepository<CopilotSession, UUID> {
    List<CopilotSession> findTop30ByAdminIdOrderByLastMessageAtDesc(UUID adminId);
}
