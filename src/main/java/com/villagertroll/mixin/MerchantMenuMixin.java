package com.villagertroll.mixin;

import com.villagertroll.VillagerTrollState;
import com.villagertroll.prank.FreeTradeAccess;
import com.villagertroll.prank.MerchantMenuAccess;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MerchantContainer;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffers;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Adapts MerchantMenu (Yarn MerchantScreenHandler) strictly for whitelisted free-trade sessions:
 * auto-fills the result slot, avoids pulling emeralds from player inventory, caps shift-click
 * to one trade per click, and clears client session state when closed.
 */
@Mixin(MerchantMenu.class)
public abstract class MerchantMenuMixin implements MerchantMenuAccess {
	@Shadow
	@Final
	private Merchant trader;

	@Shadow
	@Final
	private MerchantContainer tradeContainer;

	@Unique
	private Player villagerTroll$player;

	@Override
	public Merchant villagerTroll$getTrader() {
		return this.trader;
	}

	@Unique
	private boolean villagerTroll$isFreeSession() {
		int syncId = ((AbstractContainerMenu) (Object) this).containerId;
		return FreeTradeAccess.isFreeTrade(this.trader, this.villagerTroll$player, syncId);
	}

	@Inject(
			method = "<init>(ILnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/item/trading/Merchant;)V",
			at = @At("TAIL")
	)
	private void villagerTroll$capturePlayerAndPopulate(int containerId, Inventory inventory, Merchant trader, CallbackInfo ci) {
		this.villagerTroll$player = inventory.player;
		if (this.villagerTroll$isFreeSession()) {
			this.tradeContainer.updateSellItem();
		}
	}

	@Inject(method = "setOffers", at = @At("TAIL"))
	private void villagerTroll$refreshFreeOfferOnSync(MerchantOffers offers, CallbackInfo ci) {
		if (this.villagerTroll$isFreeSession()) {
			this.tradeContainer.updateSellItem();
		}
	}

	@Inject(method = "moveFromInventoryToPaymentSlot", at = @At("HEAD"), cancellable = true)
	private void villagerTroll$skipAutoPullingPaymentItems(int slot, ItemCost cost, CallbackInfo ci) {
		if (this.villagerTroll$isFreeSession()) {
			ci.cancel();
		}
	}

	@Inject(method = "quickMoveStack", at = @At("RETURN"), cancellable = true)
	private void villagerTroll$preventShiftClickFlood(Player player, int slotIndex, CallbackInfoReturnable<ItemStack> cir) {
		if (slotIndex == 2 && !cir.getReturnValue().isEmpty() && this.villagerTroll$isFreeSession()) {
			cir.setReturnValue(ItemStack.EMPTY);
		}
	}

	@Inject(method = "removed", at = @At("TAIL"))
	private void villagerTroll$clearClientSessionOnClose(Player player, CallbackInfo ci) {
		if (this.trader.isClientSide()) {
			VillagerTrollState.clearClientSession(((AbstractContainerMenu) (Object) this).containerId);
		}
	}
}
