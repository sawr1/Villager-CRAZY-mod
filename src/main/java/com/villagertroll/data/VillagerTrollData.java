package com.villagertroll.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.villagertroll.VillagerTrollMod;
import com.villagertroll.VillagerTrollState;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Persistent per-villager prank data stored via Fabric Data Attachments,
 * surviving chunk unloads and world restarts.
 */
public record VillagerTrollData(
		boolean personalityRolled,
		boolean stubbornPayer,
		Set<UUID> intimidatedPlayerUuids
) {
	public static final float STUBBORN_PAYER_CHANCE = 0.10F;

	public static final Codec<VillagerTrollData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.BOOL.optionalFieldOf("personality_rolled", false).forGetter(VillagerTrollData::personalityRolled),
			Codec.BOOL.optionalFieldOf("stubborn_payer", false).forGetter(VillagerTrollData::stubbornPayer),
			UUIDUtil.CODEC_SET.optionalFieldOf("intimidated_players", Set.of()).forGetter(VillagerTrollData::intimidatedPlayerUuids)
	).apply(instance, (rolled, stubborn, uuids) -> new VillagerTrollData(rolled, stubborn, Set.copyOf(uuids))));

	public static final AttachmentType<VillagerTrollData> ATTACHMENT = AttachmentRegistry.create(
			VillagerTrollMod.id("villager_data"),
			builder -> builder
					.persistent(CODEC)
					.initializer(VillagerTrollData::empty)
	);

	public static VillagerTrollData empty() {
		return new VillagerTrollData(false, false, Set.of());
	}

	/**
	 * Forces static registration of the persistent attachment type during mod initialization.
	 */
	public static void register() {
		// Static field initialization registers the Fabric Data Attachment.
	}

	public static VillagerTrollData get(AbstractVillager villager) {
		VillagerTrollData data = villager.getAttached(ATTACHMENT);
		return data != null ? data : empty();
	}

	/**
	 * Rolls {@code stubbornPayer} (10% chance) exactly once on a villager's first
	 * player interaction or damage event, then persists the result permanently.
	 */
	public static VillagerTrollData ensurePersonalityRolled(AbstractVillager villager) {
		VillagerTrollData current = get(villager);
		if (current.personalityRolled()) {
			return current;
		}

		boolean isStubborn = villager.getRandom().nextFloat() < STUBBORN_PAYER_CHANCE;
		VillagerTrollData updated = new VillagerTrollData(true, isStubborn, current.intimidatedPlayerUuids());
		villager.setAttached(ATTACHMENT, updated);
		return updated;
	}

	/**
	 * Records damage specifically dealt by a {@link Player}. Non-stubborn (90%) villagers
	 * add that player's UUID to their persistent {@code intimidatedPlayerUuids} whitelist;
	 * stubborn (10%) villagers refuse free trades.
	 */
	public static IntimidationResult recordPlayerDamage(AbstractVillager villager, UUID playerUuid) {
		VillagerTrollData current = ensurePersonalityRolled(villager);
		if (current.stubbornPayer()) {
			return new IntimidationResult(true, false);
		}

		if (current.intimidatedPlayerUuids().contains(playerUuid)) {
			return new IntimidationResult(false, false);
		}

		Set<UUID> nextUuids = new HashSet<>(current.intimidatedPlayerUuids());
		nextUuids.add(playerUuid);
		VillagerTrollData updated = new VillagerTrollData(true, false, Set.copyOf(nextUuids));
		villager.setAttached(ATTACHMENT, updated);
		return new IntimidationResult(false, true);
	}

	/**
	 * Returns {@code true} only if the master switch is enabled, the villager is not a
	 * Stubborn Payer, and {@code player}'s UUID is in this villager's intimidated whitelist.
	 */
	public static boolean canPlayerFreeload(AbstractVillager villager, Player player) {
		if (!VillagerTrollState.isEnabled() || player == null) {
			return false;
		}
		VillagerTrollData data = get(villager);
		return !data.stubbornPayer() && data.intimidatedPlayerUuids().contains(player.getUUID());
	}

	public record IntimidationResult(boolean stubbornPayer, boolean newlyIntimidated) {
	}
}
