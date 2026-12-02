package com.example.stalkermod;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** Matériau de Traqueur avec description (servira aux recettes d'armes TaCZ). */
public class MaterialItem extends Item {
    private final String id;

    public MaterialItem(Properties props, String id) {
        super(props);
        this.id = id;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item." + StalkerMod.MODID + "." + id + ".desc").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip." + StalkerMod.MODID + ".material").withStyle(ChatFormatting.DARK_AQUA));
    }
}
