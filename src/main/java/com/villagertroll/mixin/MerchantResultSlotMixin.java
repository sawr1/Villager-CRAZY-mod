package com.villagertroll.mixin;

import com.villagertroll.prank.FreeTradeAccess;
import net.minecraft.stats.Stats;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MerchantContainer;
import net.minecraft.world.inventory.MerchantResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Grants zero-dollar output items without consuming emeralds or payment items,
 * strictly when the trading player is on this villager's intimidated whitelist.
 */
@Mixin(MerchantResultSlot.class)
public abstract class MerchantResultSlotMixin extends Slot {
	@Shadow
	@Final
	private MerchantContainer slots;

	@Shadow
	@Final
	private Merchant merchant;

	protected MerchantResultSlotMixin(Container container, int slot, int x, int y, Slot.Section section) {
		super(container, slot, x, y, section);
	}

	@Shadow
	protected abstract void checkTakeAchievements(ItemStack stack);

	@Inject(method = "mayPickup", at = @At("HEAD"), cancellable = true)
	private void villagerTroll$allowFreePickup(Player player, CallbackInfoReturnable<Boolean> cir) {
		if (!FreeTradeAccess.isFreeTrade(this.merchant, player)) {
			return;
		}
		if (this.slots.getActiveOffer() != null) {
			cir.setReturnValue(super.mayPickup(player));
		}
	}

	@Inject(method = "onTake", at = @At("HEAD"), cancellable = true)
	private void villagerTroll$takeWithoutConsumingPayment(Player player, ItemStack stack, CallbackInfo ci) {
		if (!FreeTradeAccess.isFreeTrade(this.merchant, player)) {
			return;
		}

		this.checkTakeAchievements(stack);
		MerchantOffer activeOffer = this.slots.getActiveOffer();
		if (activeOffer != null) {
			this.merchant.notifyTrade(activeOffer);
			player.awardStat(Stats.TRADED_WITH_VILLAGER);
			this.slots.setItem(0, this.slots.getItem(0));
			this.slots.setItem(1, this.slots.getItem(1));
			this.merchant.overrideXp(this.merchant.getVillagerXp() + activeOffer.getXp());
		}
		ci.cancel();
	}
}
