package com.wecare.barber.web;

import com.wecare.barber.dto.Dtos.ShopSearchResult;
import com.wecare.barber.security.AuthUser;
import com.wecare.barber.service.FavoriteService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Favourite shops of the logged-in user (any role). Login is required by SecurityConfig's
 * anyRequest().authenticated(): /api/favorites matches none of the public rules.
 */
@RestController
@RequestMapping("/api/favorites")
public class FavoriteController {

    private final FavoriteService favorites;

    public FavoriteController(FavoriteService favorites) {
        this.favorites = favorites;
    }

    @GetMapping
    public List<ShopSearchResult> mine(@AuthenticationPrincipal AuthUser me) {
        return favorites.mine(me);
    }

    @PutMapping("/{shopId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void add(@AuthenticationPrincipal AuthUser me, @PathVariable Long shopId) {
        favorites.add(me, shopId);
    }

    @DeleteMapping("/{shopId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@AuthenticationPrincipal AuthUser me, @PathVariable Long shopId) {
        favorites.remove(me, shopId);
    }
}
