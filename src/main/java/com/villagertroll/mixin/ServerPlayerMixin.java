package com.villagertroll.mixin;

import com.villagertroll.network.MerchantFreeTradePayload;
import com.villagertroll.prank.FreeTradeAccess;
import com.villagertroll.prank.MerchantMenuAccess;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.protocol.game.ClientboundMerchantOffersPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Synchronizes per-player, per-villager free-trade eligibility right before merchant offers
 * are transmitted to the client, and displays unlocked stock for whitelisted players.
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin {
	@Shadow
	public ServerGamePacketListenerImpl connection;

	@Inject(method = "sendMerchantOffers", at = @At("HEAD"), cancellable = true)
	private void villagerTroll$syncSessionAndOffers(
			int containerId,
			MerchantOffers offers,
			int villagerLevel,
			int villagerXp,
			boolean showProgress,
			boolean canRestock,
			CallbackInfo ci
	) {
		ServerPlayer self = (ServerPlayer) (Object) this;
		AbstractContainerMenu menu = self.containerMenu;
		if (!(menu instanceof MerchantMenuAccess menuAccess) || menu.containerId != containerId) {
			return;
		}

		Merchant trader = menuAccess.villagerTroll$getTrader();
		boolean free = FreeTradeAccess.isFreeTrade(trader, self);

		if (ServerPlayNetworking.canSend(self, MerchantFreeTradePayload.TYPE)) {
			ServerPlayNetworking.send(self, new MerchantFreeTradePayload(containerId, free));
		}

		if (free) {
			MerchantOffers unlockedCopy = offers.copy();
			for (MerchantOffer offer : unlockedCopy) {
				offer.resetUses();
			}
			this.connection.send(new ClientboundMerchantOffersPacket(
					containerId,
					unlockedCopy,
					villagerLevel,
					villagerXp,
					showProgress,
					canRestock
			));
			ci.cancel();
		}
	}
}
