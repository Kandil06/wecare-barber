package com.wecare.barber.domain;

/**
 * Fixed list of categories customers can filter by. Each shop adds its own services
 * (name, price, expected duration) under one of these categories.
 */
public enum ServiceCategory {

    // Packages: several services sold together at one price, listed separately for men and women
    MEN_PACKAGE("Men's packages", ShopType.MEN),
    WOMEN_PACKAGE("Women's packages", ShopType.WOMEN),

    // Barber (men) services
    HAIRCUT("Haircuts", ShopType.MEN),
    HAIR_SCALP_TREATMENT("Hair and scalp treatments", ShopType.UNISEX),
    BEARD_STYLING("Beard styling", ShopType.MEN),
    FACIAL_SKIN_CARE("Facial and skin care", ShopType.UNISEX),
    VIP_TREATMENT("VIP treatment service", ShopType.UNISEX),
    HAND_FOOT_CARE("Hand and foot care", ShopType.UNISEX),
    ADVANCED_SKIN_CARE("Advanced skin care", ShopType.UNISEX),
    MASSAGE("Massages", ShopType.UNISEX),
    HAIR_BEARD_COLOURING("Specialized hair and beard colouring", ShopType.MEN),
    TONER_COLOUR_CORRECTION("Hair toner and colour correction", ShopType.UNISEX),
    HENNA("Henna for hair or beard", ShopType.UNISEX),
    BEARD_STRAIGHTENING("Beard straightening or smoothing", ShopType.MEN),
    PROTEIN_KERATIN("Hair protein and keratin treatments", ShopType.UNISEX),
    GROOM_SERVICES("Groom services", ShopType.MEN),
    HOME_BARBERING("Home barbering service", ShopType.MEN),

    // Women's salon services
    WOMEN_HAIR("Hair services (cut, styling, colour, balayage)", ShopType.WOMEN),
    FACIAL_EYEBROW("Facial and eyebrow services", ShopType.WOMEN),
    NAILS("Nail services", ShopType.WOMEN),
    HAIR_REMOVAL("Hair removal (threading, waxing)", ShopType.WOMEN),
    MAKEUP("Makeup services", ShopType.WOMEN),
    BRIDAL_OCCASION("Bridal and special-occasion services", ShopType.WOMEN),
    CHILDREN_HAIRCUT("Children's haircuts and styling", ShopType.UNISEX),
    HIJAB_STYLING("Hijab styling for special occasions", ShopType.WOMEN),
    CONSULTATION("Hair and beauty consultations", ShopType.UNISEX),
    HOME_SALON("Home salon services", ShopType.WOMEN);

    private final String displayName;
    private final ShopType audience;

    ServiceCategory(String displayName, ShopType audience) {
        this.displayName = displayName;
        this.audience = audience;
    }

    public String getDisplayName() {
        return displayName;
    }

    public ShopType getAudience() {
        return audience;
    }

    public boolean isPackage() {
        return this == MEN_PACKAGE || this == WOMEN_PACKAGE;
    }

    /** MEN services can't be sold by a WOMEN-only shop and vice versa; UNISEX shops can sell both. */
    public boolean allowedIn(ShopType shopType) {
        return audience == ShopType.UNISEX || shopType == ShopType.UNISEX || audience == shopType;
    }
}
