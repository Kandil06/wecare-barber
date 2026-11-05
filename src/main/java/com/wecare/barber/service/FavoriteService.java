package com.wecare.barber.service;

import com.wecare.barber.domain.Favorite;
import com.wecare.barber.domain.ServiceOffering;
import com.wecare.barber.domain.Shop;
import com.wecare.barber.dto.Dtos.ServiceResponse;
import com.wecare.barber.dto.Dtos.ShopSearchResult;
import com.wecare.barber.repo.FavoriteRepository;
import com.wecare.barber.repo.ReviewRepository;
import com.wecare.barber.repo.ReviewRepository.Rating;
import com.wecare.barber.repo.ShopRepository;
import com.wecare.barber.repo.UserRepository;
import com.wecare.barber.security.AuthUser;
import com.wecare.barber.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** The heart button: a logged-in user's saved shops. */
@Service
public class FavoriteService {

    private final FavoriteRepository favorites;
    private final ShopRepository shops;
    private final UserRepository users;
    private final ReviewRepository reviews;

    public FavoriteService(FavoriteRepository favorites, ShopRepository shops, UserRepository users,
                           ReviewRepository reviews) {
        this.favorites = favorites;
        this.shops = shops;
        this.users = users;
        this.reviews = reviews;
    }

    /**
     * Saved shops, newest first, in the same shape as search results. Shops that are switched off or whose
     * owner isn't approved are left out of the list (the row is kept, so they come back if the shop does).
     */
    @Transactional(readOnly = true)
    public List<ShopSearchResult> mine(AuthUser me) {
        List<Shop> listed = favorites.findByUserWithShop(me.id()).stream()
                .map(Favorite::getShop)
                .filter(Shop::isListed)
                .toList();
        Map<Long, Rating> ratings = reviews.ratingsFor(listed.stream().map(Shop::getId).toList());
        return listed.stream().map(s -> toResult(s, ratings.getOrDefault(s.getId(), Rating.NONE))).toList();
    }

    /** Idempotent: saving a shop twice keeps one row. 404 if the shop isn't visible to customers. */
    @Transactional
    public void add(AuthUser me, Long shopId) {
        Shop shop = shops.findById(shopId).filter(Shop::isListed).orElseThrow(() -> ApiException.notFound("Shop"));
        if (favorites.existsByUserIdAndShopId(me.id(), shopId)) return;
        favorites.save(new Favorite(users.getReferenceById(me.id()), shop));
    }

    /** Idempotent: removing a shop that isn't saved (or doesn't exist) is fine. */
    @Transactional
    public void remove(AuthUser me, Long shopId) {
        favorites.deleteByUserAndShop(me.id(), shopId);
    }

    /** No location or date filters here, so distance and next free slot are empty; services are all active ones. */
    private static ShopSearchResult toResult(Shop s, Rating rating) {
        List<ServiceOffering> active = s.getServices().stream()
                .filter(ServiceOffering::isActive)
                .sorted(Comparator.comparing(ServiceOffering::getPrice))
                .toList();
        return new ShopSearchResult(s.getId(), s.getName(), s.getShopType(), s.getLogoUrl(), s.getAddress(),
                s.getCity(), s.getLatitude(), s.getLongitude(), null, s.isHomeServiceAvailable(),
                active.isEmpty() ? null : active.getFirst().getPrice(),
                active.stream().map(ServiceResponse::of).toList(), null, s.isFeatured(),
                rating.average(), rating.count());
    }
}
