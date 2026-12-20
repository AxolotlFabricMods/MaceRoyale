package org.axolotlmods.maceroyale.mixin;

import net.minecraft.world.entity.animal.happyghast.HappyGhast;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(HappyGhast.class)
public interface TransportGhastInvoker {
    @Invoker("setServerStillTimeout")
    void maceroyale$setStillTimeout(int ticks);
}
