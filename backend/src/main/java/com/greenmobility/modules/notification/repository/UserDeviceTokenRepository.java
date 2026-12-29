package com.greenmobility.modules.notification.repository;

import com.greenmobility.modules.notification.entity.UserDeviceToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserDeviceTokenRepository extends JpaRepository<UserDeviceToken, UUID> {
    Optional<UserDeviceToken> findByUserIdAndFcmToken(UUID userId, String fcmToken);
    List<UserDeviceToken> findByUserIdAndIsActiveTrue(UUID userId);
}
