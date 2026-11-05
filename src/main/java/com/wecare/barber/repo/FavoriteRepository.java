package com.wecare.barber.repo;

import com.wecare.barber.domain.Favorite;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface FavoriteRepository extends JpaRepository<Favorite, Long> {

    /** Newest first, with the shop and its owner loaded so listing doesn't need one query per row. */
    @Query("select f from Favorite f join fetch f.shop s join fetch s.owner where f.user.id = :userId order by f.createdAt desc, f.id desc")
    List<Favorite> findByUserWithShop(@Param("userId") Long userId);

    boolean existsByUserIdAndShopId(Long userId, Long shopId);

    long countByUserId(Long userId);

    @Modifying
    @Query("delete from Favorite f where f.user.id = :userId and f.shop.id = :shopId")
    int deleteByUserAndShop(@Param("userId") Long userId, @Param("shopId") Long shopId);

    @Modifying
    @Query("delete from Favorite f where f.user.id = :userId")
    int deleteByUser(@Param("userId") Long userId);

    /** Removes everyone's favourites that point at shops owned by this user. */
    @Modifying
    @Query("delete from Favorite f where f.shop.id in (select s.id from Shop s where s.owner.id = :ownerId)")
    int deleteByShopOwner(@Param("ownerId") Long ownerId);
}
