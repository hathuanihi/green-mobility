package com.greenmobility.modules.dispute.repository;

import com.greenmobility.modules.dispute.entity.DisputeCategory;
import com.greenmobility.modules.dispute.entity.DisputeStatus;
import com.greenmobility.modules.dispute.entity.TripDispute;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface TripDisputeRepository extends JpaRepository<TripDispute, UUID> {

    List<TripDispute> findByReporterIdOrderByCreatedAtDesc(UUID reporterId);

    boolean existsByTripIdAndReporterIdAndStatusIn(UUID tripId, UUID reporterId, Collection<DisputeStatus> statuses);

    List<TripDispute> findAllByOrderByCreatedAtDesc();

    @Query("SELECT d FROM TripDispute d WHERE " +
            "(:status IS NULL OR d.status = :status) AND " +
            "(:priority IS NULL OR d.priority = :priority) AND " +
            "(:category IS NULL OR d.category = :category) " +
            "ORDER BY d.createdAt DESC")
    List<TripDispute> searchAdmin(@Param("status") DisputeStatus status,
                                  @Param("priority") String priority,
                                  @Param("category") DisputeCategory category);

    long countByStatus(DisputeStatus status);

    long countByStatusIn(Collection<DisputeStatus> statuses);
}
