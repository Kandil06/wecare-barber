package com.wecare.barber.repo;

import com.wecare.barber.domain.Shop;
import com.wecare.barber.domain.VerificationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ShopRepository extends JpaRepository<Shop, Long> {

    List<Shop> findByOwnerId(Long ownerId);

    /** Coarse bounding-box pre-filter; exact distance is computed in SearchService. */
    @Query("""
            select s from Shop s
            where s.active = true
              and s.owner.verificationStatus = com.wecare.barber.domain.VerificationStatus.APPROVED
              and s.latitude between :minLat and :maxLat
              and s.longitude between :minLng and :maxLng
            """)
    List<Shop> findActiveInBox(@Param("minLat") double minLat, @Param("maxLat") double maxLat,
                               @Param("minLng") double minLng, @Param("maxLng") double maxLng);

    /** Shops customers can see: switched on, and the owner's ID is approved. */
    List<Shop> findByActiveTrueAndOwnerVerificationStatus(VerificationStatus status);

    List<Shop> findByActiveTrueAndFeaturedTrueAndOwnerVerificationStatus(VerificationStatus status);

    /** Serialises concurrent bookings for the same shop so two customers can't take the last chair. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Shop s where s.id = :id")
    Optional<Shop> findByIdForUpdate(@Param("id") Long id);
}
