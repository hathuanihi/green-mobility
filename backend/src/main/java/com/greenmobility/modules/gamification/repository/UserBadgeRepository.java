package com.greenmobility.modules.gamification.repository;

import com.greenmobility.modules.gamification.entity.UserBadge;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserBadgeRepository extends JpaRepository<UserBadge, UUID> {

    List<UserBadge> findByUserIdOrderByUnlockedAtDesc(UUID userId);

    Optional<UserBadge> findByUserIdAndBadgeId(UUID userId, UUID badgeId);

    boolean existsByUserIdAndBadgeId(UUID userId, UUID badgeId);

    long countByUserId(UUID userId);

    @Modifying
    @Query(value = """
            INSERT INTO user_badges (id, user_id, badge_id, unlocked_at, progress_value, notified)
            VALUES (uuid_generate_v4(), :userId, :badgeId, CURRENT_TIMESTAMP, :progressValue, FALSE)
            ON CONFLICT (user_id, badge_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfNotExists(@Param("userId") UUID userId,
                          @Param("badgeId") UUID badgeId,
                          @Param("progressValue") BigDecimal progressValue);

    @Query("SELECT ub.badgeId, COUNT(ub.id) FROM UserBadge ub GROUP BY ub.badgeId")
    List<Object[]> countUnlocksGroupByBadgeId();
}
