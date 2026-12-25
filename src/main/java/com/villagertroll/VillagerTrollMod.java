package com.villagertroll;

import com.villagertroll.command.TrollTradeCommand;
import com.villagertroll.data.VillagerTrollData;
import com.villagertroll.network.MerchantFreeTradePayload;
import com.villagertroll.network.TrollTradeSyncPayload;
import com.villagertroll.prank.VillagerPrankManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Main entrypoint for Villager Zero Dollar Club (mod ID: {@code villager_troll}).
 */
public class VillagerTrollMod implements ModInitializer {
	public static final String MOD_ID = "villager_troll";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// Register persistent per-villager Data Attachment
		VillagerTrollData.register();

		// Register S2C network payloads
		PayloadTypeRegistry.clientboundPlay().register(
				TrollTradeSyncPayload.TYPE,
				TrollTradeSyncPayload.STREAM_CODEC
		);
		PayloadTypeRegistry.clientboundPlay().register(
				MerchantFreeTradePayload.TYPE,
				MerchantFreeTradePayload.STREAM_CODEC
		);

		// Register /trolltrade on|off master switch command
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
				TrollTradeCommand.register(dispatcher)
		);

		// Roll stubborn-payer personality once on first player interaction with a villager
		UseEntityCallback.EVENT.register((player, level, hand, entity, hitResult) -> {
			if (!level.isClientSide() && entity instanceof AbstractVillager villager) {
				VillagerTrollData.ensurePersonalityRolled(villager);
			}
			return InteractionResult.PASS;
		});

		// Handle any damage dealt to villagers (intimidation whitelist for players + 40%/60% escape split)
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamageTaken, damageTaken, blocked) -> {
			if (!blocked && damageTaken > 0.0F && entity instanceof AbstractVillager villager && villager.isAlive()) {
				VillagerPrankManager.onVillagerDamaged(villager, source);
			}
		});

		// Sync current master toggle state when a player joins
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			if (ServerPlayNetworking.canSend(handler, TrollTradeSyncPayload.TYPE)) {
				sender.sendPacket(new TrollTradeSyncPayload(VillagerTrollState.isEnabled()));
			}
		});

		// Drive active obstacle-avoiding high-speed ground escapes and panic scurries
		ServerTickEvents.END_LEVEL_TICK.register(VillagerPrankManager::tickLevel);

		// Reset transient runtime state across server lifecycle transitions
		ServerLifecycleEvents.SERVER_STARTING.register(server -> {
			VillagerTrollState.resetToDefault();
			VillagerPrankManager.reset();
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> VillagerPrankManager.reset());

		LOGGER.info("Villager Zero Dollar Club initialized! Intimidate villagers to unlock $0 trades (if you can catch them).");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
