package com.wecare.barber.repo;

import com.wecare.barber.domain.LoginChallenge;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface LoginChallengeRepository extends JpaRepository<LoginChallenge, String> {

    /** Row lock, so parallel wrong guesses are counted one at a time and can't beat the attempt limit. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from LoginChallenge c where c.id = :id")
    Optional<LoginChallenge> findByIdForUpdate(@Param("id") String id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from LoginChallenge c where c.user.id = :userId")
    Optional<LoginChallenge> findByUserForUpdate(@Param("userId") Long userId);

    @Modifying
    @Query("delete from LoginChallenge c where c.user.id = :userId")
    int deleteByUser(@Param("userId") Long userId);

    /** Expired codes are removed, but a lock stays until it runs out, so deleting a row can't undo a lockout. */
    @Modifying
    @Query("delete from LoginChallenge c where (c.lockedUntil is null and c.expiresAt < :now) or c.lockedUntil < :now")
    int deleteExpired(@Param("now") Instant now);
}
