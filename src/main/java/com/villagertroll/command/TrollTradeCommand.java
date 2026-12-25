package com.villagertroll.command;

import com.mojang.brigadier.CommandDispatcher;
import com.villagertroll.VillagerTrollState;
import com.villagertroll.network.MerchantFreeTradePayload;
import com.villagertroll.network.TrollTradeSyncPayload;
import com.villagertroll.prank.FreeTradeAccess;
import com.villagertroll.prank.MerchantMenuAccess;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.trading.Merchant;

/**
 * Registers the {@code /trolltrade on} and {@code /trolltrade off} master toggle command.
 */
public final class TrollTradeCommand {
	private TrollTradeCommand() {
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(
				Commands.literal("trolltrade")
						.requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
						.executes(context -> {
							boolean active = VillagerTrollState.isEnabled();
							context.getSource().sendSuccess(
									() -> Component.literal("[Villager Zero Dollar Club] Prank mode is currently ")
											.withStyle(ChatFormatting.GOLD)
											.append(Component.literal(active ? "ON" : "OFF")
													.withStyle(active ? ChatFormatting.GREEN : ChatFormatting.RED, ChatFormatting.BOLD)),
									false
							);
							return 1;
						})
						.then(Commands.literal("on").executes(context -> setPrankMode(context.getSource(), true)))
						.then(Commands.literal("off").executes(context -> setPrankMode(context.getSource(), false)))
		);
	}

	private static int setPrankMode(CommandSourceStack source, boolean enabled) {
		VillagerTrollState.setEnabled(enabled);

		MinecraftServer server = source.getServer();
		TrollTradeSyncPayload togglePayload = new TrollTradeSyncPayload(enabled);
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (ServerPlayNetworking.canSend(player, TrollTradeSyncPayload.TYPE)) {
				ServerPlayNetworking.send(player, togglePayload);
			}
			if (player.containerMenu instanceof MerchantMenu merchantMenu
					&& merchantMenu instanceof MerchantMenuAccess menuAccess) {
				Merchant trader = menuAccess.villagerTroll$getTrader();
				boolean freeSession = FreeTradeAccess.isFreeTrade(trader, player);
				if (ServerPlayNetworking.canSend(player, MerchantFreeTradePayload.TYPE)) {
					ServerPlayNetworking.send(player, new MerchantFreeTradePayload(merchantMenu.containerId, freeSession));
				}
				player.sendMerchantOffers(
						merchantMenu.containerId,
						trader.getOffers(),
						merchantMenu.getTraderLevel(),
						trader.getVillagerXp(),
						trader.showProgressBar(),
						trader.canRestock()
				);
				merchantMenu.updateSellItem();
				merchantMenu.broadcastChanges();
			}
		}

		Component statusMessage = enabled
				? Component.literal("[Villager Zero Dollar Club] Prank mode is now ON! Intimidate villagers to unlock $0 unlimited trades (watch out for the 10% stubborn ones!).")
						.withStyle(ChatFormatting.GREEN)
				: Component.literal("[Villager Zero Dollar Club] Prank mode is now OFF. All villagers use normal trading and vanilla reactions.")
						.withStyle(ChatFormatting.YELLOW);

		source.sendSuccess(() -> statusMessage, true);
		return 1;
	}
}
