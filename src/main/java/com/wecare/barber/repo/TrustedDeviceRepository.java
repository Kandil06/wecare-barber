package com.wecare.barber.repo;

import com.wecare.barber.domain.TrustedDevice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface TrustedDeviceRepository extends JpaRepository<TrustedDevice, Long> {

    Optional<TrustedDevice> findByTokenHash(String tokenHash);

    @Modifying
    @Query("delete from TrustedDevice d where d.user.id = :userId")
    int deleteByUser(@Param("userId") Long userId);

    @Modifying
    @Query("delete from TrustedDevice d where d.expiresAt < :now")
    int deleteExpired(@Param("now") Instant now);
}
