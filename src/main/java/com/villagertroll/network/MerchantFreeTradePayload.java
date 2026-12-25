package com.villagertroll.network;

import com.villagertroll.VillagerTrollMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server-to-client payload informing a player whether their currently open
 * {@link net.minecraft.world.inventory.MerchantMenu} qualifies for zero-dollar free trading.
 */
public record MerchantFreeTradePayload(int containerId, boolean freeTrade) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<MerchantFreeTradePayload> TYPE =
			new CustomPacketPayload.Type<>(VillagerTrollMod.id("merchant_free_trade"));

	public static final StreamCodec<RegistryFriendlyByteBuf, MerchantFreeTradePayload> STREAM_CODEC =
			StreamCodec.of(
					(buf, payload) -> {
						buf.writeVarInt(payload.containerId());
						buf.writeBoolean(payload.freeTrade());
					},
					buf -> new MerchantFreeTradePayload(buf.readVarInt(), buf.readBoolean())
			);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
