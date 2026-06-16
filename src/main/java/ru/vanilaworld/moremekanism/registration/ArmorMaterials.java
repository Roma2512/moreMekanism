package ru.vanilaworld.moremekanism.registration;

import net.minecraft.Util;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.neoforge.registries.DeferredRegister;
import java.util.EnumMap;
import java.util.List;

public class ArmorMaterials {
    public static final DeferredRegister<ArmorMaterial> ARMOR_MATERIALS =
            DeferredRegister.create(BuiltInRegistries.ARMOR_MATERIAL, "moremekanism");

    public static final Holder<ArmorMaterial> ANTIGRAVITY_JETPACK_MATERIAL = ARMOR_MATERIALS.register(
            "antigravity_jetpack",
            () -> new ArmorMaterial(
                    Util.make(new EnumMap<>(ArmorItem.Type.class), map -> {
                        map.put(ArmorItem.Type.CHESTPLATE, 0);
                    }),
                    0,
                    SoundEvents.ARMOR_EQUIP_IRON,
                    () -> Ingredient.of(),
                    List.of(new ArmorMaterial.Layer(
                            ResourceLocation.fromNamespaceAndPath("moremekanism", "antigravity_jetpack")
                    )),
                    0.0f,
                    1.0f
            )
    );
}