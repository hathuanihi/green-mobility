package com.greenmobility.modules.pricing.repository;

import com.greenmobility.modules.drivervehicle.entity.VehicleType;
import com.greenmobility.modules.pricing.entity.FareConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface FareConfigRepository extends JpaRepository<FareConfig, UUID> {
    Optional<FareConfig> findByVehicleTypeAndIsActiveTrue(VehicleType vehicleType);
    List<FareConfig> findByIsActiveTrueOrderByVehicleTypeAsc();
    List<FareConfig> findByVehicleTypeOrderByEffectiveFromDesc(VehicleType vehicleType);
    List<FareConfig> findAllByOrderByEffectiveFromDesc();
}
