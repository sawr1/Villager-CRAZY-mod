package com.villagertroll.client;

import com.villagertroll.VillagerTrollState;
import com.villagertroll.network.MerchantFreeTradePayload;
import com.villagertroll.network.TrollTradeSyncPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.world.inventory.MerchantMenu;

/**
 * Client entrypoint synchronizing master toggle state and per-container free-trade eligibility.
 */
public class VillagerTrollClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(TrollTradeSyncPayload.TYPE, (payload, context) ->
				context.client().execute(() -> {
					VillagerTrollState.setEnabled(payload.enabled());
					if (context.client().player != null
							&& context.client().player.containerMenu instanceof MerchantMenu merchantMenu) {
						merchantMenu.updateSellItem();
					}
				})
		);

		ClientPlayNetworking.registerGlobalReceiver(MerchantFreeTradePayload.TYPE, (payload, context) ->
				context.client().execute(() -> {
					VillagerTrollState.setClientSession(payload.containerId(), payload.freeTrade());
					if (context.client().player != null
							&& context.client().player.containerMenu instanceof MerchantMenu merchantMenu
							&& merchantMenu.containerId == payload.containerId()) {
						merchantMenu.updateSellItem();
					}
				})
		);

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> VillagerTrollState.resetToDefault());
	}
}
