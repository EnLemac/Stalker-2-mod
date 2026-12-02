package com.example.stalkermod;

import com.example.stalkermod.entity.StalkerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Quand un Traqueur de palier 1 porterait le coup fatal à un joueur, il lance la scène d'exécution à la place. */
@Mod.EventBusSubscriber(modid = StalkerMod.MODID)
public class ExecutionEvents {
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDamage(LivingDamageEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        Entity src = e.getSource().getEntity();
        if (!(src instanceof StalkerEntity s) || s.getTier() > 2) return;
        if (s.isFinishing()) return;                                  // le coup final de la scène passe
        if (s.isExecuting()) { e.setCanceled(true); return; }         // pas de dégâts pendant la scène
        if (p.isCreative() || p.isSpectator()) return;
        if (p.getHealth() - e.getAmount() > 0) return;                // pas mortel : coup normal
        e.setCanceled(true);
        s.startExecution(p);
    }
}
