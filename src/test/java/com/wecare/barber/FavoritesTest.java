package com.wecare.barber;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wecare.barber.repo.FavoriteRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The heart button: GET / PUT / DELETE /api/favorites, and cleanup when accounts are deleted. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class FavoritesTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    FavoriteRepository favorites;

    @Test
    void addListIdempotentAddAndRemove() throws Exception {
        String owner = verifiedOwner("fav-owner1@test.com");
        long shopA = listedShop(owner, "Fav Shop A");
        long shopB = listedShop(owner, "Fav Shop B");
        String customer = registerCustomer("fav-cust1@test.com");

        assertThat(call(get("/api/favorites"), customer, null, 200)).isEmpty();

        call(put("/api/favorites/" + shopA), customer, null, 204);
        call(put("/api/favorites/" + shopB), customer, null, 204);
        call(put("/api/favorites/" + shopA), customer, null, 204); // second tap: still one row

        JsonNode list = call(get("/api/favorites"), customer, null, 200);
        assertThat(list).hasSize(2);
        // Newest first, in the search-result shape with rating and price
        assertThat(list.get(0).get("id").asLong()).isEqualTo(shopB);
        assertThat(list.get(1).get("id").asLong()).isEqualTo(shopA);
        assertThat(list.get(1).get("name").asText()).isEqualTo("Fav Shop A");
        assertThat(list.get(1).get("fromPrice").asInt()).isEqualTo(200);
        assertThat(list.get(1).has("averageRating")).isTrue();
        assertThat(list.get(1).get("reviewCount").asInt()).isZero();

        call(delete("/api/favorites/" + shopA), customer, null, 204);
        call(delete("/api/favorites/" + shopA), customer, null, 204); // already gone: still fine
        call(delete("/api/favorites/999999"), customer, null, 204);   // never existed: still fine
        list = call(get("/api/favorites"), customer, null, 200);
        assertThat(list).hasSize(1);
        assertThat(list.get(0).get("id").asLong()).isEqualTo(shopB);

        // Each user has their own list
        String other = registerCustomer("fav-cust1b@test.com");
        assertThat(call(get("/api/favorites"), other, null, 200)).isEmpty();
    }

    @Test
    void unlistedShopIs404_andHiddenShopsDropOutOfTheList() throws Exception {
        String owner = verifiedOwner("fav-owner2@test.com");
        long shopId = listedShop(owner, "Fav Shop Hidden");
        String customer = registerCustomer("fav-cust2@test.com");

        call(put("/api/favorites/999999"), customer, null, 404);
        call(put("/api/favorites/" + shopId), customer, null, 204);

        // The owner switches the shop off: it leaves the list and can't be added again
        call(patch("/api/owner/shops/" + shopId + "/active?value=false"), owner, null, 200);
        assertThat(call(get("/api/favorites"), customer, null, 200)).isEmpty();
        call(put("/api/favorites/" + shopId), customer, null, 404);

        // Switched back on: the saved row was kept, so it shows again
        call(patch("/api/owner/shops/" + shopId + "/active?value=true"), owner, null, 200);
        assertThat(call(get("/api/favorites"), customer, null, 200)).hasSize(1);
    }

    @Test
    void needsLogin() throws Exception {
        call(get("/api/favorites"), null, null, 401);
        call(put("/api/favorites/1"), null, null, 401);
        call(delete("/api/favorites/1"), null, null, 401);
        call(get("/api/favorites"), "not-a-real-token", null, 401);
    }

    @Test
    void anyRoleCanUseFavorites() throws Exception {
        String owner = verifiedOwner("fav-owner4@test.com");
        long shopId = listedShop(owner, "Fav Shop Owner Likes");
        call(put("/api/favorites/" + shopId), owner, null, 204);
        assertThat(call(get("/api/favorites"), owner, null, 200)).hasSize(1);
    }

    @Test
    void deletingAccounts_removesTheirFavourites_andFavouritesOfTheirShops() throws Exception {
        String owner = verifiedOwner("fav-owner5@test.com");
        long shopId = listedShop(owner, "Fav Shop Deleted");
        String keeper = registerCustomer("fav-cust5a@test.com");
        JsonNode leaverReg = registerCustomerFull("fav-cust5b@test.com");
        String leaver = leaverReg.get("token").asText();
        long leaverId = leaverReg.get("user").get("id").asLong();

        call(put("/api/favorites/" + shopId), keeper, null, 204);
        call(put("/api/favorites/" + shopId), leaver, null, 204);

        // A customer deletes their account: their favourites go, the other customer's stay
        call(post("/api/auth/delete-account"), leaver, """
                {"password":"password123"}""", 204);
        assertThat(favorites.countByUserId(leaverId)).isZero();
        assertThat(call(get("/api/favorites"), keeper, null, 200)).hasSize(1);

        // The shop owner deletes theirs: nobody's favourites point at the shop any more
        call(post("/api/auth/delete-account"), owner, """
                {"password":"password123"}""", 204);
        assertThat(favorites.findAll()).noneMatch(f -> f.getShop().getId() == shopId);
        assertThat(call(get("/api/favorites"), keeper, null, 200)).isEmpty();
    }

    // ---------- helpers ----------

    private long listedShop(String owner, String name) throws Exception {
        long shopId = call(post("/api/owner/shops"), owner, """
                {"name":"%s","shopType":"MEN","phone":"01012345678","city":"Cairo","latitude":30.0444,"longitude":31.2357,"chairs":1}"""
                .formatted(name), 201).get("id").asLong();
        call(post("/api/owner/shops/" + shopId + "/services"), owner, """
                {"category":"HAIRCUT","name":"Cut","price":200,"durationMinutes":30}""", 201);
        call(get("/api/shops/" + shopId), null, null, 200); // visible to customers
        return shopId;
    }

    private String verifiedOwner(String email) throws Exception {
        String owner = registerOwner(email);
        String admin = adminToken();
        for (JsonNode v : call(get("/api/admin/verifications"), admin, null, 200)) {
            if (v.get("email").asText().equals(email)) {
                call(post("/api/admin/verifications/" + v.get("id").asLong() + "/approve"), admin, null, 200);
            }
        }
        return owner;
    }

    private String registerOwner(String email) throws Exception {
        String res = mvc.perform(multipart("/api/auth/register/owner").file(idPhoto("front")).file(idPhoto("back"))
                        .param("email", email).param("password", "password123").param("fullName", "Test")
                        .param("city", "Cairo").param("area", "Zamalek").param("address", "12 Brazil St")
                        .param("latitude", "30.0626").param("longitude", "31.2197")
                        .param("idNumber", "2900 1011 234567"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(res).get("token").asText();
    }

    private static MockMultipartFile idPhoto(String part) {
        return new MockMultipartFile(part, part + ".jpg", "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3});
    }

    private String registerCustomer(String email) throws Exception {
        return registerCustomerFull(email).get("token").asText();
    }

    private JsonNode registerCustomerFull(String email) throws Exception {
        return call(post("/api/auth/register"), null, """
                {"email":"%s","password":"password123","fullName":"Test"}""".formatted(email), 201);
    }

    private String adminToken() throws Exception {
        return call(post("/api/auth/login"), null, """
                {"identifier":"admin@wecare.app","password":"password123"}""", 200).get("token").asText();
    }

    private JsonNode call(MockHttpServletRequestBuilder req, String token, String body, int expected) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        String res = mvc.perform(req).andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
        return res.isEmpty() ? null : json.readTree(res);
    }
}
