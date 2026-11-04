package com.wecare.barber.repo;

import com.wecare.barber.domain.PasswordReset;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface PasswordResetRepository extends JpaRepository<PasswordReset, String> {

    /** Row lock, so parallel wrong guesses are counted one at a time and can't beat the attempt limit. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from PasswordReset r where r.id = :id")
    Optional<PasswordReset> findByIdForUpdate(@Param("id") String id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from PasswordReset r where r.user.id = :userId")
    Optional<PasswordReset> findByUserForUpdate(@Param("userId") Long userId);

    @Modifying
    @Query("delete from PasswordReset r where r.user.id = :userId")
    int deleteByUser(@Param("userId") Long userId);

    /** Expired codes are removed, but a lock stays until it runs out, so deleting a row can't undo a lockout. */
    @Modifying
    @Query("delete from PasswordReset r where (r.lockedUntil is null and r.expiresAt < :now) or r.lockedUntil < :now")
    int deleteExpired(@Param("now") Instant now);
}
