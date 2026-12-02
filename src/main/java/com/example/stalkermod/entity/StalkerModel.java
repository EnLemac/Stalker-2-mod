package com.example.stalkermod.entity;

import com.example.stalkermod.StalkerMod;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

public class StalkerModel extends GeoModel<StalkerEntity> {
    @Override public ResourceLocation getModelResource(StalkerEntity e) {
        return new ResourceLocation(StalkerMod.MODID, e.getTier() <= 2 ? "geo/stalker_t" + e.getTier() + ".geo.json" : "geo/stalker.geo.json");
    }
    @Override public ResourceLocation getTextureResource(StalkerEntity e) {
        return new ResourceLocation(StalkerMod.MODID, "textures/entity/stalker_t" + e.getTier() + ".png");
    }
    @Override public ResourceLocation getAnimationResource(StalkerEntity e) {
        return new ResourceLocation(StalkerMod.MODID, e.getTier() <= 2 ? "animations/stalker_t1.animation.json" : "animations/stalker.animation.json");
    }
}
