package com.villagertroll.network;

import com.villagertroll.VillagerTrollMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server-to-client payload synchronizing whether zero-dollar prank trading is currently enabled.
 */
public record TrollTradeSyncPayload(boolean enabled) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<TrollTradeSyncPayload> TYPE =
			new CustomPacketPayload.Type<>(VillagerTrollMod.id("troll_trade_sync"));

	public static final StreamCodec<RegistryFriendlyByteBuf, TrollTradeSyncPayload> STREAM_CODEC =
			StreamCodec.of(
					(buf, payload) -> buf.writeBoolean(payload.enabled()),
					buf -> new TrollTradeSyncPayload(buf.readBoolean())
			);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
