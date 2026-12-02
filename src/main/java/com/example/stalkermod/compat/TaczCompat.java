package com.example.stalkermod.compat;

import com.example.stalkermod.StalkerMod;
import com.example.stalkermod.entity.StalkerEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;

import java.lang.reflect.Method;

/**
 * Compatibilité TaCZ sans dépendance de compilation : on s'abonne par réflexion à
 * GunShootEvent. Chaque tir alerte les Traqueurs dans 48 blocs.
 */
public final class TaczCompat {
    private static Method getShooter;

    private TaczCompat() {}

    @SuppressWarnings("unchecked")
    public static void register() {
        try {
            Class<?> cls = Class.forName("com.tacz.guns.api.event.common.GunShootEvent");
            getShooter = cls.getMethod("getShooter");
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, (Class<Event>) cls, TaczCompat::onShoot);
            StalkerMod.LOGGER.info("[StalkerMod] Compat TaCZ active (GunShootEvent)");
        } catch (Throwable t) {
            StalkerMod.LOGGER.warn("[StalkerMod] GunShootEvent introuvable, les tirs TaCZ n'alerteront pas les Traqueurs : {}", t.toString());
        }
    }

    private static void onShoot(Event e) {
        try {
            Object shooter = getShooter.invoke(e);
            if (shooter instanceof LivingEntity le && !le.level().isClientSide) {
                le.level().getEntitiesOfClass(StalkerEntity.class, le.getBoundingBox().inflate(48))
                        .forEach(s -> s.hearNoise(le.position(), 48));
            }
        } catch (Throwable ignored) {
        }
    }
}
