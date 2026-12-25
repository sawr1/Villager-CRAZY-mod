package com.villagertroll.mixin;

import com.villagertroll.prank.HighSpeedEscapeHandler;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Temporarily suppresses competing vanilla AI (Brain, PathNavigation, MoveControl, LookControl)
 * strictly while a villager is in Mode 2 (High-Speed Ground Escape), running the dedicated
 * high-speed steering controller right before physics movement to eliminate twitching and jitter.
 * Mode 1 (Accelerated Vanilla Flee) and all non-escaping mobs remain 100% untouched.
 */
@Mixin(Mob.class)
public abstract class MobMixin {
	@Inject(method = "serverAiStep", at = @At("HEAD"), cancellable = true)
	private void villagerTroll$overrideAiDuringHighSpeedEscape(CallbackInfo ci) {
		if ((Object) this instanceof AbstractVillager villager
				&& villager.level() instanceof ServerLevel serverLevel
				&& HighSpeedEscapeHandler.isEscaping(villager)) {
			HighSpeedEscapeHandler.tickEscape(serverLevel, villager);
			ci.cancel();
		}
	}
}
