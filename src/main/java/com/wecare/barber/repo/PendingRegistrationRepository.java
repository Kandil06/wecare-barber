package com.wecare.barber.repo;

import com.wecare.barber.domain.PendingRegistration;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface PendingRegistrationRepository extends JpaRepository<PendingRegistration, String> {

    /** Row lock, so parallel wrong guesses are counted one at a time and can't beat the attempt limit. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PendingRegistration p where p.id = :id")
    Optional<PendingRegistration> findByIdForUpdate(@Param("id") String id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PendingRegistration p where p.email = :email")
    Optional<PendingRegistration> findByEmailForUpdate(@Param("email") String email);

    /** Expired codes are removed, but a lock stays until it runs out, so deleting a row can't undo a lockout. */
    @Modifying
    @Query("delete from PendingRegistration p where (p.lockedUntil is null and p.expiresAt < :now) or p.lockedUntil < :now")
    int deleteExpired(@Param("now") Instant now);
}
