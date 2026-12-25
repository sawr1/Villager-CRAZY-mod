package com.villagertroll.prank;

import com.villagertroll.VillagerTrollState;
import com.villagertroll.data.VillagerTrollData;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.trading.Merchant;

/**
 * Central eligibility gate determining whether a specific trading session grants
 * zero-dollar free trades on either logical side.
 */
public final class FreeTradeAccess {
	private FreeTradeAccess() {
	}

	public static boolean isFreeTrade(Merchant merchant, Player player) {
		if (!VillagerTrollState.isEnabled() || merchant == null) {
			return false;
		}
		if (merchant.isClientSide()) {
			return VillagerTrollState.isClientSessionFree();
		}
		if (merchant instanceof AbstractVillager villager && player != null) {
			return VillagerTrollData.canPlayerFreeload(villager, player);
		}
		return false;
	}

	public static boolean isFreeTrade(Merchant merchant, Player player, int containerId) {
		if (!VillagerTrollState.isEnabled() || merchant == null) {
			return false;
		}
		if (merchant.isClientSide()) {
			return VillagerTrollState.isClientSessionFree(containerId);
		}
		if (merchant instanceof AbstractVillager villager && player != null) {
			return VillagerTrollData.canPlayerFreeload(villager, player);
		}
		return false;
	}
}
