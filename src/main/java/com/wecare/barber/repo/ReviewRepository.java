package com.wecare.barber.repo;

import com.wecare.barber.domain.Review;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public interface ReviewRepository extends JpaRepository<Review, Long> {

    List<Review> findByShopIdOrderByCreatedAtDesc(Long shopId);

    boolean existsByBookingId(Long bookingId);

    /** Rows of [shopId, averageRating, reviewCount] for shops that have at least one review. */
    @Query("select r.shop.id, avg(r.rating), count(r) from Review r where r.shop.id in :shopIds group by r.shop.id")
    List<Object[]> ratingStats(@Param("shopIds") Collection<Long> shopIds);

    record Rating(double average, int count) {
        public static final Rating NONE = new Rating(0, 0);
    }

    /** Average (one decimal) and count per shop; shops without reviews are missing from the map. */
    default Map<Long, Rating> ratingsFor(Collection<Long> shopIds) {
        if (shopIds.isEmpty()) return Map.of();
        Map<Long, Rating> result = new HashMap<>();
        for (Object[] row : ratingStats(shopIds)) {
            double avg = Math.round(((Number) row[1]).doubleValue() * 10) / 10.0;
            result.put((Long) row[0], new Rating(avg, ((Number) row[2]).intValue()));
        }
        return result;
    }
}
