package com.greenmobility.modules.pricing.repository;

import com.greenmobility.modules.pricing.entity.PromoUsage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PromoUsageRepository extends JpaRepository<PromoUsage, UUID> {
    Optional<PromoUsage> findByTripId(UUID tripId);
    long countByCampaignIdAndUserIdAndStatusIn(UUID campaignId, UUID userId, Collection<String> statuses);
}
