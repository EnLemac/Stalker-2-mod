package com.example.stalkermod.entity;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class StalkerRenderer extends GeoEntityRenderer<StalkerEntity> {
    /** Le nouveau modèle du rang 1 est ajusté pour que le crâne mesure 2 blocs. */
    private static final float TIER1_SCALE = 0.784f;

    public StalkerRenderer(EntityRendererProvider.Context ctx, int tier) {
        super(ctx, new StalkerModel());
        float scale = tier == 1 ? TIER1_SCALE : tier == 2 ? TIER1_SCALE * 1.25f : (1 + tier) / 2.2f;
        withScale(scale);
        this.shadowRadius = 0.9f * scale * 1.2f;
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }
}
