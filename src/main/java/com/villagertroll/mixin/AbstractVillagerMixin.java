package com.villagertroll.mixin;

import com.villagertroll.prank.FreeTradeAccess;
import com.villagertroll.prank.VillagerPrankManager;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hooks AbstractVillager (parent of Villager / Yarn VillagerEntity) after a trade completes:
 * for whitelisted free-trading players, resets offer uses for unlimited stock and triggers
 * breakdown reactions plus the VASA Honorary Freeloader advancement milestone.
 */
@Mixin(AbstractVillager.class)
public abstract class AbstractVillagerMixin {
	@Inject(method = "notifyTrade", at = @At("TAIL"))
	private void villagerTroll$onNotifyTrade(MerchantOffer offer, CallbackInfo ci) {
		AbstractVillager self = (AbstractVillager) (Object) this;
		if (!FreeTradeAccess.isFreeTrade((Merchant) self, self.getTradingPlayer())) {
			return;
		}
		offer.resetUses();
		VillagerPrankManager.onFreeTrade(self, offer);
	}
}
