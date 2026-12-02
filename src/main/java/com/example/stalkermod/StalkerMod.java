package com.example.stalkermod;

import com.example.stalkermod.compat.TaczCompat;
import com.example.stalkermod.entity.StalkerEntity;
import com.example.stalkermod.entity.StalkerRenderer;
import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

@Mod(StalkerMod.MODID)
public class StalkerMod {
    public static final String MODID = "stalkermod";
    public static final Logger LOGGER = LogUtils.getLogger();
    public static final int TIERS = 4;

    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, MODID);
    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MODID);
    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);

    public static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, MODID);
    public static final RegistryObject<SoundEvent> HISS = SOUNDS.register("stalker_hiss",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(MODID, "stalker_hiss")));
    private static RegistryObject<SoundEvent> sound(String id) {
        return SOUNDS.register(id, () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(MODID, id)));
    }
    public static final RegistryObject<SoundEvent> AMBIENT = sound("stalker_ambient");
    public static final RegistryObject<SoundEvent> HURT    = sound("stalker_hurt");
    public static final RegistryObject<SoundEvent> DEATH   = sound("stalker_death");
    public static final RegistryObject<SoundEvent> STEP    = sound("stalker_step");
    public static final RegistryObject<SoundEvent> CHATTER = sound("stalker_chatter");
    public static final RegistryObject<SoundEvent> LAND    = sound("stalker_land");
    public static final RegistryObject<SoundEvent> JUMP    = sound("stalker_jump");
    public static final RegistryObject<SoundEvent> BITE    = sound("stalker_bite");
    public static final RegistryObject<SoundEvent> WHIP    = sound("stalker_whip");

    /** Rang 1 : 2 blocs de haut. Chaque rang ajoute 1 bloc de hauteur. */
    public static final List<RegistryObject<EntityType<StalkerEntity>>> STALKERS = new ArrayList<>();
    public static final List<RegistryObject<Item>> EGGS = new ArrayList<>();

    static {
        int[] eggColors = {0x3cff9a, 0xaa5aff, 0xff8c28, 0xff3232};
        for (int t = 1; t <= TIERS; t++) {
            final int tier = t;
            final float height = 1 + t;                 // 2, 3, 4, 5 blocs
            final float width = 0.8f * height / 2.0f;   // proportionnel
            RegistryObject<EntityType<StalkerEntity>> type = ENTITIES.register("stalker_t" + t,
                    () -> EntityType.Builder.<StalkerEntity>of((et, level) -> new StalkerEntity(et, level, tier), MobCategory.MONSTER)
                            .sized(width, height).clientTrackingRange(10).build(MODID + ":stalker_t" + tier));
            STALKERS.add(type);
            EGGS.add(ITEMS.register("stalker_t" + t + "_spawn_egg",
                    () -> new ForgeSpawnEggItem(type, 0x0d0d0d, eggColors[tier - 1], new Item.Properties().rarity(Rarity.values()[Math.min(3, tier - 1)]))));
        }
    }

    // Loot (matériaux pour tes futures armes TaCZ)
    private static RegistryObject<Item> material(String id, Rarity rarity) {
        return ITEMS.register(id, () -> new MaterialItem(new Item.Properties().rarity(rarity), id));
    }
    public static final RegistryObject<Item> STALKER_SKIN  = material("stalker_skin",  Rarity.UNCOMMON);
    public static final RegistryObject<Item> STALKER_BRAIN = material("stalker_brain", Rarity.RARE);
    public static final RegistryObject<Item> STALKER_EYE = material("stalker_eye", Rarity.RARE);
    public static final RegistryObject<Item> STALKER_CLAW  = material("stalker_claw",  Rarity.UNCOMMON);
    public static final RegistryObject<Item> STALKER_FANG  = material("stalker_fang",  Rarity.UNCOMMON);
    public static final RegistryObject<Item> STALKER_BLADE = material("stalker_blade", Rarity.RARE);

    public static final RegistryObject<CreativeModeTab> STALKER_TAB = TABS.register("stalker_tab",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup." + MODID))
                    .icon(() -> new ItemStack(EGGS.get(0).get()))
                    .displayItems((params, out) -> {
                        for (RegistryObject<Item> egg : EGGS) out.accept(egg.get());
                        out.accept(STALKER_SKIN.get());
                        out.accept(STALKER_BRAIN.get());
                        out.accept(STALKER_EYE.get());
                        out.accept(STALKER_CLAW.get());
                        out.accept(STALKER_FANG.get());
                        out.accept(STALKER_BLADE.get());
                    })
                    .build());

    public StalkerMod() {
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        ITEMS.register(bus);
        ENTITIES.register(bus);
        TABS.register(bus);
        SOUNDS.register(bus);
        bus.addListener(this::attributes);
        if (ModList.get().isLoaded("tacz")) {
            TaczCompat.register();
        }
        LOGGER.info("[StalkerMod] chargé, {} rangs (TaCZ présent : {})", TIERS, ModList.get().isLoaded("tacz"));
    }

    private void attributes(EntityAttributeCreationEvent e) {
        for (int i = 0; i < TIERS; i++) {
            e.put(STALKERS.get(i).get(), StalkerEntity.createAttributes(i + 1).build());
        }
    }

    @Mod.EventBusSubscriber(modid = MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class ClientEvents {
        @SubscribeEvent
        public static void renderers(EntityRenderersEvent.RegisterRenderers e) {
            for (int i = 0; i < TIERS; i++) {
                final int tier = i + 1;
                e.<StalkerEntity>registerEntityRenderer(STALKERS.get(i).get(), ctx -> new StalkerRenderer(ctx, tier));
            }
        }
    }
}
