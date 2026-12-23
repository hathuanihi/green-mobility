package com.greenmobility.modules.gamification.repository;

import com.greenmobility.modules.gamification.entity.EcoBadge;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface EcoBadgeRepository extends JpaRepository<EcoBadge, UUID> {

    List<EcoBadge> findByActiveTrueOrderByDisplayOrderAsc();

    Optional<EcoBadge> findByCode(String code);
}
