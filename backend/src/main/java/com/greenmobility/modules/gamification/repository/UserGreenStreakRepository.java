package com.greenmobility.modules.gamification.repository;

import com.greenmobility.modules.gamification.entity.UserGreenStreak;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserGreenStreakRepository extends JpaRepository<UserGreenStreak, UUID> {

    @Modifying
    @Query(value = """
            INSERT INTO user_green_streaks (user_id, current_streak_days, longest_streak_days, total_active_days, updated_at)
            VALUES (:userId, 0, 0, 0, CURRENT_TIMESTAMP)
            ON CONFLICT (user_id) DO NOTHING
            """, nativeQuery = true)
    void insertIfNotExists(@Param("userId") UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM UserGreenStreak s WHERE s.userId = :userId")
    Optional<UserGreenStreak> findByIdWithLock(@Param("userId") UUID userId);
}
