package com.villagertroll.mixin;

import com.villagertroll.prank.FreeTradeAccess;
import net.minecraft.world.inventory.MerchantContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Populates the merchant result slot with the selected trade offer even when payment slots
 * are empty, strictly for players whitelisted on this villager.
 */
@Mixin(MerchantContainer.class)
public abstract class MerchantContainerMixin {
	@Shadow
	@Final
	private Merchant merchant;

	@Shadow
	private MerchantOffer activeOffer;

	@Shadow
	private int selectionHint;

	@Shadow
	private int futureXp;

	@Shadow
	public abstract ItemStack getItem(int slot);

	@Shadow
	public abstract void setItem(int slot, ItemStack stack);

	@Inject(method = "updateSellItem", at = @At("HEAD"), cancellable = true)
	private void villagerTroll$populateFreeTradeResult(CallbackInfo ci) {
		if (!FreeTradeAccess.isFreeTrade(this.merchant, this.merchant.getTradingPlayer())) {
			return;
		}

		MerchantOffers offers = this.merchant.getOffers();
		if (offers.isEmpty()) {
			return;
		}

		int index = (this.selectionHint >= 0 && this.selectionHint < offers.size()) ? this.selectionHint : 0;
		MerchantOffer selectedOffer = offers.get(index);

		this.activeOffer = selectedOffer;
		this.setItem(2, selectedOffer.assemble());
		this.futureXp = selectedOffer.getXp();
		this.merchant.notifyTradeUpdated(this.getItem(2));
		ci.cancel();
	}
}
