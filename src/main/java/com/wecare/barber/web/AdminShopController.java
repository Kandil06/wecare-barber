package com.wecare.barber.web;

import com.wecare.barber.dto.Dtos.AdminShopRow;
import com.wecare.barber.dto.Dtos.HideShopRequest;
import com.wecare.barber.service.AdminShopService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Admin Shops tab. GET and hide/unhide: admins and moderators. Featured (PATCH .../featured): admins only. */
@RestController
@RequestMapping("/api/admin/shops")
public class AdminShopController {

    private final AdminShopService shops;

    public AdminShopController(AdminShopService shops) {
        this.shops = shops;
    }

    @GetMapping
    public List<AdminShopRow> list(@RequestParam(required = false) String q,
                                   @RequestParam(required = false) String filter) {
        return shops.list(q, filter);
    }

    @PostMapping("/{shopId}/hide")
    public AdminShopRow hide(@PathVariable Long shopId, @Valid @RequestBody HideShopRequest req) {
        return shops.hide(shopId, req.reason());
    }

    @PostMapping("/{shopId}/unhide")
    public AdminShopRow unhide(@PathVariable Long shopId) {
        return shops.unhide(shopId);
    }
}
