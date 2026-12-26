package me.totalfreedom.totalfreedommod.shop.items;

import java.util.List;
import java.util.Optional;

import org.bukkit.Color;

public enum PortalGunColorTheme
{
    DEFAULT("default", "Blue", "Orange", 0x286EFF, 0xFF8719, false),
    CRIMSON_VIOLET("crimson_violet", "Crimson", "Violet", 0xE63946, 0x9B5DE5, true),
    EMERALD_CYAN("emerald_cyan", "Emerald", "Cyan", 0x2ECC71, 0x00D9E8, true),
    GOLD_ROSE("gold_rose", "Gold", "Rose", 0xF4C542, 0xFF5C8A, true),
    ICE_MAGENTA("ice_magenta", "Ice", "Magenta", 0x76E4F7, 0xD946EF, true),
    TEAL_AMBER("teal_amber", "Teal", "Amber", 0x009688, 0xFF9F1C, true),
    LIME_PINK("lime_pink", "Lime", "Pink", 0xA3E635, 0xF472B6, true);

    public static final int PRICE = 1000;
    private static final List<PortalGunColorTheme> AVAILABLE =
            List.of(DEFAULT, CRIMSON_VIOLET, EMERALD_CYAN, GOLD_ROSE, ICE_MAGENTA, TEAL_AMBER, LIME_PINK);

    private final String id;
    private final String firstName;
    private final String secondName;
    private final int firstColorRgb;
    private final int secondColorRgb;
    private final Color firstColor;
    private final Color secondColor;
    private final boolean purchasable;

    PortalGunColorTheme(
            String id,
            String firstName,
            String secondName,
            int firstColorRgb,
            int secondColorRgb,
            boolean purchasable)
    {
        this.id = id;
        this.firstName = firstName;
        this.secondName = secondName;
        this.firstColorRgb = firstColorRgb;
        this.secondColorRgb = secondColorRgb;
        this.firstColor = Color.fromRGB(firstColorRgb);
        this.secondColor = Color.fromRGB(secondColorRgb);
        this.purchasable = purchasable;
    }

    public static List<PortalGunColorTheme> availableThemes()
    {
        return AVAILABLE;
    }

    public static Optional<PortalGunColorTheme> find(String id)
    {
        for (PortalGunColorTheme theme : values())
        {
            if (theme.id.equalsIgnoreCase(id))
                return Optional.of(theme);
        }

        return Optional.empty();
    }

    public String id()
    {
        return id;
    }

    public String purchaseId()
    {
        return "portalcolor:" + id;
    }

    public String firstName()
    {
        return firstName;
    }

    public String secondName()
    {
        return secondName;
    }

    public int firstColorRgb()
    {
        return firstColorRgb;
    }

    public int secondColorRgb()
    {
        return secondColorRgb;
    }

    public Color firstColor()
    {
        return firstColor;
    }

    public Color secondColor()
    {
        return secondColor;
    }

    public boolean isPurchasable()
    {
        return purchasable;
    }
}
