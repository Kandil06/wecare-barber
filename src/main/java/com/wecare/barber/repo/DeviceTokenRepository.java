package com.wecare.barber.repo;

import com.wecare.barber.domain.DeviceToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface DeviceTokenRepository extends JpaRepository<DeviceToken, Long> {

    Optional<DeviceToken> findByToken(String token);

    List<DeviceToken> findByUserId(Long userId);

    /** Account deletion and bans: the user's phones stop getting pushes. */
    @Transactional
    @Modifying
    @Query("delete from DeviceToken d where d.user.id = :userId")
    int deleteByUser(@Param("userId") Long userId);

    /** Logout: removes the token only if it belongs to the caller. */
    @Transactional
    @Modifying
    @Query("delete from DeviceToken d where d.token = :token and d.user.id = :userId")
    int deleteByTokenAndUser(@Param("token") String token, @Param("userId") Long userId);

    /** FCM says the app was uninstalled or the token expired. */
    @Transactional
    @Modifying
    @Query("delete from DeviceToken d where d.token = :token")
    int deleteByTokenValue(@Param("token") String token);
}
