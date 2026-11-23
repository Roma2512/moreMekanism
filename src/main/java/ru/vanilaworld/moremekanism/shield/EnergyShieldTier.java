package ru.vanilaworld.moremekanism.shield;

import mekanism.api.energy.IEnergyContainer;
import mekanism.common.util.StorageUtils;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.jetbrains.annotations.Nullable;
import ru.vanilaworld.moremekanism.items.EnergyShield;
import ru.vanilaworld.moremekanism.items.EnergyShieldAdvanced;
import ru.vanilaworld.moremekanism.items.EnergyShieldElite;
import ru.vanilaworld.moremekanism.items.EnergyShieldUltimate;

public enum EnergyShieldTier {
    BASIC(1, 0x5efcb6, 0xb8ffe2, 1, 1.0f, 3, 2.0f, false, false, 1.05f, DisplayMode.ALWAYS_ON),
    ADVANCED(2, 0xfc7e69, 0xffc870, 2, 1.35f, 3, 2.0f, false, false, 1.15f, DisplayMode.FULL_ON_HIT),
    ELITE(3, 0x4af5fc, 0x7a96ff, 2, 1.7f, 4, 2.5f, true, false, 1.28f, DisplayMode.LOCALIZED_ON_HIT),
    ULTIMATE(4, 0xf485fc, 0x4af5fc, 3, 2.15f, 4, 2.5f, true, true, 1.42f, DisplayMode.LOCALIZED_ON_HIT);

    public enum DisplayMode {
        /** Shield dome stays continuously visible while active (Basic). */
        ALWAYS_ON,
        /** Whole shield dome flashes into view when struck (Advanced). */
        FULL_ON_HIT,
        /** Only the localized section where the hit landed materializes (Elite & Ultimate). */
        LOCALIZED_ON_HIT
    }

    public static final String ACTIVE_TAG = "active";

    private final byte id;
    private final int primaryColor;
    private final int secondaryColor;
    private final int ringCount;
    private final float scanSpeed;
    private final int uTiling;
    private final float vTiling;
    private final boolean hasSecondaryShell;
    private final boolean prismaticShift;
    private final float soundPitch;
    private final DisplayMode displayMode;

    EnergyShieldTier(int id, int primaryColor, int secondaryColor, int ringCount, float scanSpeed,
                     int uTiling, float vTiling, boolean hasSecondaryShell, boolean prismaticShift,
                     float soundPitch, DisplayMode displayMode) {
        this.id = (byte) id;
        this.primaryColor = primaryColor;
        this.secondaryColor = secondaryColor;
        this.ringCount = ringCount;
        this.scanSpeed = scanSpeed;
        this.uTiling = uTiling;
        this.vTiling = vTiling;
        this.hasSecondaryShell = hasSecondaryShell;
        this.prismaticShift = prismaticShift;
        this.soundPitch = soundPitch;
        this.displayMode = displayMode;
    }

    public byte getId() {
        return id;
    }

    public int getPrimaryColor() {
        return primaryColor;
    }

    public int getSecondaryColor() {
        return secondaryColor;
    }

    public float getPrimaryR() {
        return ((primaryColor >> 16) & 0xFF) / 255.0f;
    }

    public float getPrimaryG() {
        return ((primaryColor >> 8) & 0xFF) / 255.0f;
    }

    public float getPrimaryB() {
        return (primaryColor & 0xFF) / 255.0f;
    }

    public float getSecondaryR() {
        return ((secondaryColor >> 16) & 0xFF) / 255.0f;
    }

    public float getSecondaryG() {
        return ((secondaryColor >> 8) & 0xFF) / 255.0f;
    }

    public float getSecondaryB() {
        return (secondaryColor & 0xFF) / 255.0f;
    }

    public int getRingCount() {
        return ringCount;
    }

    public float getScanSpeed() {
        return scanSpeed;
    }

    public int getUTiling() {
        return uTiling;
    }

    public float getVTiling() {
        return vTiling;
    }

    public boolean hasSecondaryShell() {
        return hasSecondaryShell;
    }

    public boolean hasPrismaticShift() {
        return prismaticShift;
    }

    public float getSoundPitch() {
        return soundPitch;
    }

    public DisplayMode getDisplayMode() {
        return displayMode;
    }

    @Nullable
    public static EnergyShieldTier byId(byte id) {
        return switch (id) {
            case 1 -> BASIC;
            case 2 -> ADVANCED;
            case 3 -> ELITE;
            case 4 -> ULTIMATE;
            default -> null;
        };
    }

    @Nullable
    public static EnergyShieldTier forItem(Item item) {
        if (item instanceof EnergyShieldUltimate) return ULTIMATE;
        if (item instanceof EnergyShieldElite) return ELITE;
        if (item instanceof EnergyShieldAdvanced) return ADVANCED;
        if (item instanceof EnergyShield) return BASIC;
        return null;
    }

    public static boolean isStackActive(ItemStack stack) {
        if (stack.isEmpty() || forItem(stack.getItem()) == null) {
            return false;
        }
        CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
        if (customData == null) {
            return false;
        }
        CompoundTag tag = customData.copyTag();
        if (!tag.getBoolean(ACTIVE_TAG)) {
            return false;
        }
        IEnergyContainer container = StorageUtils.getEnergyContainer(stack, 0);
        return container == null || container.getEnergy() > 0;
    }

    public static float getEnergyRatio(ItemStack stack) {
        IEnergyContainer container = StorageUtils.getEnergyContainer(stack, 0);
        if (container == null || container.getMaxEnergy() <= 0) {
            return 1.0f;
        }
        return Math.max(0.0f, Math.min(1.0f, (float) container.getEnergy() / (float) container.getMaxEnergy()));
    }

    @Nullable
    public static ActiveShieldInfo findActiveShield(Player player) {
        EnergyShieldTier bestTier = null;
        float bestRatio = 0.0f;

        for (ItemStack stack : player.getInventory().items) {
            EnergyShieldTier tier = forItem(stack.getItem());
            if (tier != null && isStackActive(stack)) {
                if (bestTier == null || tier.id > bestTier.id) {
                    bestTier = tier;
                    bestRatio = getEnergyRatio(stack);
                }
            }
        }

        for (ItemStack stack : player.getInventory().offhand) {
            EnergyShieldTier tier = forItem(stack.getItem());
            if (tier != null && isStackActive(stack)) {
                if (bestTier == null || tier.id > bestTier.id) {
                    bestTier = tier;
                    bestRatio = getEnergyRatio(stack);
                }
            }
        }

        return bestTier != null ? new ActiveShieldInfo(bestTier, bestRatio) : null;
    }

    public record ActiveShieldInfo(EnergyShieldTier tier, float energyRatio) {}
}
