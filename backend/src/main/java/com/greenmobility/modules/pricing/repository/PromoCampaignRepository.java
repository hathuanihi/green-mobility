package com.greenmobility.modules.pricing.repository;

import com.greenmobility.modules.pricing.entity.PromoCampaign;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PromoCampaignRepository extends JpaRepository<PromoCampaign, UUID> {

    Optional<PromoCampaign> findByCodeIgnoreCase(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PromoCampaign p WHERE UPPER(p.code) = UPPER(:code)")
    Optional<PromoCampaign> findByCodeIgnoreCaseWithLock(@Param("code") String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PromoCampaign p WHERE p.id = :id")
    Optional<PromoCampaign> findByIdWithLock(@Param("id") UUID id);

    List<PromoCampaign> findAllByOrderByCreatedAtDesc();

    @Query("SELECT p FROM PromoCampaign p WHERE p.isActive = true AND p.startsAt <= :now AND p.endsAt >= :now AND p.usedCount < p.maxTotalUses ORDER BY p.endsAt ASC")
    List<PromoCampaign> findActiveAvailable(@Param("now") Instant now);
}
