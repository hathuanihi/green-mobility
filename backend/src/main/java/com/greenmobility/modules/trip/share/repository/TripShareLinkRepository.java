package com.greenmobility.modules.trip.share.repository;

import com.greenmobility.modules.trip.share.entity.TripShareLink;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface TripShareLinkRepository extends JpaRepository<TripShareLink, UUID> {

    Optional<TripShareLink> findByShareToken(String shareToken);

    Optional<TripShareLink> findFirstByTripIdAndRevokedAtIsNullOrderByCreatedAtDesc(UUID tripId);

    List<TripShareLink> findByRevokedAtIsNullAndExpiresAtBefore(Instant cutoff);

    @Modifying
    @Query("UPDATE TripShareLink s SET s.accessCount = s.accessCount + 1 WHERE s.id = :id")
    void incrementAccessCount(@Param("id") UUID id);
}
