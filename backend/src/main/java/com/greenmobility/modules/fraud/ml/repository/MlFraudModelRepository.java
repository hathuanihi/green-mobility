package com.greenmobility.modules.fraud.ml.repository;

import com.greenmobility.modules.fraud.ml.entity.MlFraudModelRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface MlFraudModelRepository extends JpaRepository<MlFraudModelRecord, UUID> {
    Optional<MlFraudModelRecord> findByIsActiveTrue();
    List<MlFraudModelRecord> findTop10ByOrderByTrainedAtDesc();
}
