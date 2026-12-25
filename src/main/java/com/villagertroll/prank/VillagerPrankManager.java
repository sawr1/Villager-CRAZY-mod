package com.villagertroll.prank;

import com.villagertroll.VillagerTrollMod;
import com.villagertroll.VillagerTrollState;
import com.villagertroll.data.VillagerTrollData;
import net.minecraft.ChatFormatting;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Coordinates villager intimidation on damage, clearly separated Mode 1 (60% Accelerated Vanilla Flee)
 * vs Mode 2 (40% High-Speed Ground Escape via {@link HighSpeedEscapeHandler}), free-trade breakdown
 * reactions, and the VASA Honorary Freeloader advancement milestone.
 */
public final class VillagerPrankManager {
	private static final Identifier VASA_ADVANCEMENT_ID = VillagerTrollMod.id("vasa_freeloader");

	private static final int ADVANCEMENT_TRADE_THRESHOLD = 5;

	// Escape split on any damage: 40% Mode 2 (High-Speed Escape), 60% Mode 1 (Accelerated Vanilla Flee)
	private static final float HIGH_SPEED_ESCAPE_CHANCE = 0.40F;
	private static final long ESCAPE_TRIGGER_COOLDOWN_TICKS = 20L;

	// Mode 1 (Accelerated Vanilla Flee - 60%): pure vanilla panic AI + moderate SPEED (amp 2-4, 4-5s)
	private static final int VANILLA_FLEE_SPEED_MIN_AMP = 2;
	private static final int VANILLA_FLEE_SPEED_MAX_AMP = 4;
	private static final int VANILLA_FLEE_DURATION_MIN_TICKS = 80;
	private static final int VANILLA_FLEE_DURATION_EXTRA_TICKS = 21;

	// Village-wide chain reaction when Mode 2 triggers
	private static final double CHAIN_REACTION_RADIUS = 12.0;
	private static final float CHAIN_REACTION_CHANCE = 0.50F;
	private static final double CHAIN_JITTER_RADIANS = Math.toRadians(35.0);

	// Per-trade breakdown scurry duration and chat range
	private static final int PANIC_DURATION_TICKS = 45;
	private static final double NEARBY_CHAT_RANGE_SQ = 28.0 * 28.0;

	private static final List<String> PROTEST_LINES = List.of(
			"[Villager]: Hey! That's illegal!",
			"[Villager]: Call the Iron Golem!",
			"[Villager]: Stop freeloading!",
			"[Villager]: I'm going bankrupt because of you!",
			"[Villager]: Put that back! You didn't even pay!",
			"[Villager]: My emerald mortgage is ruined!",
			"[Villager]: Security! We have a Zero-Dollar Club member!",
			"[Villager]: How am I supposed to feed my baby villagers?!"
	);

	private static final List<String> STUBBORN_PAYER_LINES = List.of(
			"[Villager]: Nice try! Pay up anyway!",
			"[Villager]: Hit me all you want - full price for you!",
			"[Villager]: No freebies here! Bring real emeralds!",
			"[Villager]: You think a slap gets you a discount? Pay up!"
	);

	private static final List<String> INTIMIDATED_LINES = List.of(
			"[Villager]: Ow! Fine, you win - $0 trades for you, just don't hit me again!",
			"[Villager]: Okay, okay! Take whatever you want for free!",
			"[Villager]: Stop hitting me! Everything is $0 for you now!"
	);

	private static final List<String> HIGH_SPEED_ESCAPE_LINES = List.of(
			"[Villager]: Too fast for you! Catch me if you can!",
			"[Villager]: Nope! Engaging turbo legs!",
			"[Villager]: You'll never catch me alive!",
			"[Villager]: I'm out of here at Mach speed!"
	);

	private static final String EXTREME_ESCAPE_LINE =
			"[Villager]: THAT'S IT! I'm sprinting to another continent!!";

	private static final List<String> CHAIN_PANIC_LINES = List.of(
			"[Villager]: Run! Everybody scatter!",
			"[Villager]: This village is doomed!",
			"[Villager]: Evacuate! Zero-Dollar Club alert!",
			"[Villager]: Scatter! Protect your emeralds!"
	);

	private static final Map<UUID, Map<UUID, Integer>> PLAYER_VILLAGER_COUNTS = new HashMap<>();
	private static final Set<String> MILESTONE_TRIGGERED = new HashSet<>();
	private static final Map<UUID, Long> ESCAPE_COOLDOWNS = new HashMap<>();
	private static final Map<UUID, ActivePanicState> ACTIVE_PANICS = new HashMap<>();

	private VillagerPrankManager() {
	}

	/**
	 * Clears transient server runtime state when a world starts or stops.
	 * Persistent villager data lives on the entities via {@link VillagerTrollData#ATTACHMENT}.
	 */
	public static void reset() {
		PLAYER_VILLAGER_COUNTS.clear();
		MILESTONE_TRIGGERED.clear();
		ESCAPE_COOLDOWNS.clear();
		ACTIVE_PANICS.clear();
		HighSpeedEscapeHandler.reset();
	}

	/**
	 * Handles any damage dealt to a villager from any source (player, zombie, mob, or environment).
	 * <ul>
	 *     <li>Rolls {@code isStubbornPayer} (10%) once if not already rolled.</li>
	 *     <li>Only when damaged by a {@link Player} does a non-stubborn (90%) villager add that player's
	 *     UUID to its persistent {@code intimidatedPlayerUuids} whitelist.</li>
	 *     <li>Triggers the clearly separated 40% Mode 2 (High-Speed Ground Escape) vs 60% Mode 1
	 *     (Accelerated Vanilla Flee) split regardless of damage source or stubbornness.</li>
	 * </ul>
	 */
	public static void onVillagerDamaged(AbstractVillager villager, DamageSource source) {
		if (!VillagerTrollState.isEnabled()) {
			return;
		}
		if (!(villager.level() instanceof ServerLevel level) || !villager.isAlive()) {
			return;
		}

		// Ensure stubborn-payer personality is rolled once on first damage (if not rolled on interaction)
		VillagerTrollData.ensurePersonalityRolled(villager);

		Entity causingEntity = source.getEntity();
		Entity directEntity = source.getDirectEntity();
		Entity threatEntity = causingEntity != null ? causingEntity : directEntity;
		ServerPlayer attackingPlayer = causingEntity instanceof ServerPlayer sp ? sp : null;
		RandomSource random = level.getRandom();

		// Player-only whitelist logic: zombies, skeletons, and environmental damage NEVER unlock free trades
		if (attackingPlayer != null) {
			VillagerTrollData.IntimidationResult result =
					VillagerTrollData.recordPlayerDamage(villager, attackingPlayer.getUUID());
			if (result.stubbornPayer()) {
				String cheeky = STUBBORN_PAYER_LINES.get(random.nextInt(STUBBORN_PAYER_LINES.size()));
				sendNearbyChat(level, villager.position(), attackingPlayer,
						Component.literal(cheeky).withStyle(ChatFormatting.YELLOW));
			} else if (result.newlyIntimidated()) {
				String surrender = INTIMIDATED_LINES.get(random.nextInt(INTIMIDATED_LINES.size()));
				sendNearbyChat(level, villager.position(), attackingPlayer,
						Component.literal(surrender).withStyle(ChatFormatting.GREEN));
			}
		}

		// If already running Mode 2 High-Speed Escape, keep it active rather than resetting
		UUID villagerId = villager.getUUID();
		long gameTime = level.getGameTime();
		if (HighSpeedEscapeHandler.isEscaping(villager)) {
			HighSpeedEscapeHandler.refreshActiveEscape(villager);
			return;
		}
		if (isOnEscapeCooldown(villagerId, gameTime)) {
			return;
		}
		ESCAPE_COOLDOWNS.put(villagerId, gameTime + ESCAPE_TRIGGER_COOLDOWN_TICKS);

		// Clear separation between Mode 2 (40% High-Speed Ground Escape) and Mode 1 (60% Accelerated Vanilla Flee)
		if (random.nextFloat() < HIGH_SPEED_ESCAPE_CHANCE) {
			boolean rareExtreme = random.nextFloat() < HighSpeedEscapeHandler.RARE_EXTREME_CHANCE;
			double targetDistance = rareExtreme
					? (HighSpeedEscapeHandler.MIN_EXTREME_DISTANCE + random.nextDouble() * HighSpeedEscapeHandler.EXTRA_EXTREME_DISTANCE)
					: (HighSpeedEscapeHandler.MIN_NORMAL_DISTANCE + random.nextDouble() * HighSpeedEscapeHandler.EXTRA_NORMAL_DISTANCE);

			triggerHighSpeedEscapeMode(level, villager, threatEntity, targetDistance, rareExtreme, true);
		} else {
			triggerAcceleratedVanillaFleeMode(level, villager, source, threatEntity);
		}
	}

	/**
	 * Called on the server whenever a whitelisted player completes a zero-dollar free trade.
	 */
	public static void onFreeTrade(AbstractVillager villager, MerchantOffer offer) {
		if (!VillagerTrollState.isEnabled()) {
			return;
		}
		if (!(villager.level() instanceof ServerLevel level)) {
			return;
		}

		Player tradingPlayer = villager.getTradingPlayer();
		ServerPlayer serverPlayer = tradingPlayer instanceof ServerPlayer sp ? sp : null;
		UUID villagerId = villager.getUUID();
		UUID playerId = serverPlayer != null ? serverPlayer.getUUID() : new UUID(0L, 0L);

		int totalTradesWithVillager = incrementTotalTrades(playerId, villagerId);

		// Per-trade breakdown reaction (sounds, angry particles, hop, brief panic, English protest line)
		triggerBreakdownReaction(level, villager, serverPlayer);

		// Milestone after 5+ free trades with the same villager: thunder crack + custom advancement
		if (totalTradesWithVillager >= ADVANCEMENT_TRADE_THRESHOLD && serverPlayer != null) {
			String milestoneKey = playerId + ":" + villagerId;
			if (MILESTONE_TRIGGERED.add(milestoneKey)) {
				awardFreeloaderMilestone(level, villager, serverPlayer);
			}
		}
	}

	/**
	 * Performs periodic cleanup for Mode 2 escapes and advances short-term free-trade panic scurries.
	 * Active Mode 2 escape movement runs directly inside {@code MobMixin} before physics {@code travel()}.
	 */
	public static void tickLevel(ServerLevel level) {
		ResourceKey<Level> dimension = level.dimension();
		long gameTime = level.getGameTime();

		HighSpeedEscapeHandler.cleanupLevel(level);

		// Update short-term breakdown panic scurries (skip any villager currently in Mode 2)
		if (!ACTIVE_PANICS.isEmpty()) {
			Iterator<Map.Entry<UUID, ActivePanicState>> panicIt = ACTIVE_PANICS.entrySet().iterator();
			while (panicIt.hasNext()) {
				Map.Entry<UUID, ActivePanicState> entry = panicIt.next();
				ActivePanicState panic = entry.getValue();
				if (!panic.dimension.equals(dimension)) {
					continue;
				}
				Entity entity = level.getEntity(entry.getKey());
				if (!(entity instanceof AbstractVillager villager)
						|| !villager.isAlive()
						|| HighSpeedEscapeHandler.isEscaping(villager)
						|| panic.ticksLeft <= 0) {
					panicIt.remove();
					continue;
				}

				if (panic.ticksLeft % 10 == 0) {
					runPanicStep(level, villager);
				}
				panic.ticksLeft--;
			}
		}

		// Periodically prune expired escape cooldowns
		if (gameTime % 200L == 0L && !ESCAPE_COOLDOWNS.isEmpty()) {
			ESCAPE_COOLDOWNS.values().removeIf(untilTick -> untilTick <= gameTime);
		}
	}

	/**
	 * MODE 1 (60% chance) — Normal / Accelerated Vanilla Flee.
	 * Uses vanilla panic/flee AI plus a moderate SPEED effect (amplifier 2-4 for 4-5 seconds).
	 * Strictly applies NO custom velocity override or high-speed steering logic.
	 */
	private static void triggerAcceleratedVanillaFleeMode(
			ServerLevel level,
			AbstractVillager villager,
			DamageSource source,
			Entity threatEntity
	) {
		RandomSource random = level.getRandom();
		int speedAmp = VANILLA_FLEE_SPEED_MIN_AMP
				+ random.nextInt(VANILLA_FLEE_SPEED_MAX_AMP - VANILLA_FLEE_SPEED_MIN_AMP + 1);
		int durationTicks = VANILLA_FLEE_DURATION_MIN_TICKS + random.nextInt(VANILLA_FLEE_DURATION_EXTRA_TICKS);

		villager.addEffect(new MobEffectInstance(MobEffects.SPEED, durationTicks, speedAmp, false, true, true));
		villager.setUnhappyCounter(40);

		Vec3 fleeTarget = threatEntity != null
				? DefaultRandomPos.getPosAway(villager, 16, 7, threatEntity.position())
				: DefaultRandomPos.getPos(villager, 16, 7);

		if (villager instanceof Villager brainVillager) {
			Brain<Villager> brain = brainVillager.getBrain();
			brain.setMemory(MemoryModuleType.HURT_BY, source);
			if (threatEntity instanceof LivingEntity livingThreat) {
				brain.setMemory(MemoryModuleType.HURT_BY_ENTITY, livingThreat);
			}
			brain.eraseMemory(MemoryModuleType.PATH);
			brain.eraseMemory(MemoryModuleType.WALK_TARGET);
			brain.eraseMemory(MemoryModuleType.LOOK_TARGET);
			brain.eraseMemory(MemoryModuleType.INTERACTION_TARGET);
			brain.setActiveActivityIfPossible(Activity.PANIC);
			if (fleeTarget != null) {
				brain.setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(fleeTarget, 0.9F, 0));
			}
		}

		if (fleeTarget != null) {
			villager.getNavigation().moveTo(fleeTarget.x, fleeTarget.y, fleeTarget.z, 1.15);
		}

		level.playSound(
				null,
				villager.getX(),
				villager.getY(),
				villager.getZ(),
				SoundEvents.VILLAGER_NO,
				SoundSource.NEUTRAL,
				1.0F,
				1.20F + random.nextFloat() * 0.25F
		);
		level.sendParticles(ParticleTypes.ANGRY_VILLAGER, villager.getX(), villager.getEyeY() + 0.2, villager.getZ(), 8, 0.35, 0.25, 0.35, 0.04);
		level.sendParticles(ParticleTypes.CLOUD, villager.getX(), villager.getY() + 0.15, villager.getZ(), 8, 0.30, 0.10, 0.30, 0.04);
	}

	/**
	 * MODE 2 (40% chance) — High-Speed Escape Mode.
	 * Delegates completely to {@link HighSpeedEscapeHandler} and triggers nearby chain reactions.
	 */
	private static void triggerHighSpeedEscapeMode(
			ServerLevel level,
			AbstractVillager villager,
			Entity threatEntity,
			double targetDistance,
			boolean extremeFlee,
			boolean primaryEscape
	) {
		RandomSource random = level.getRandom();
		ACTIVE_PANICS.remove(villager.getUUID());
		ESCAPE_COOLDOWNS.put(villager.getUUID(), level.getGameTime() + ESCAPE_TRIGGER_COOLDOWN_TICKS);

		double[] dir = computeEscapeDirection(villager, threatEntity, !primaryEscape, random);
		Vec3 origin = villager.position();

		HighSpeedEscapeHandler.startEscape(level, villager, dir[0], dir[1], targetDistance);

		if (primaryEscape) {
			String line = extremeFlee
					? EXTREME_ESCAPE_LINE
					: HIGH_SPEED_ESCAPE_LINES.get(random.nextInt(HIGH_SPEED_ESCAPE_LINES.size()));
			ChatFormatting color = extremeFlee ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GOLD;
			sendNearbyOrBroadcast(level, origin, threatEntity,
					Component.literal(line).withStyle(color, ChatFormatting.BOLD), extremeFlee);
			triggerVillageChainReaction(level, villager, origin, threatEntity);
		} else {
			String panicLine = CHAIN_PANIC_LINES.get(random.nextInt(CHAIN_PANIC_LINES.size()));
			sendNearbyChat(level, origin, threatEntity instanceof ServerPlayer sp ? sp : null,
					Component.literal(panicLine).withStyle(ChatFormatting.YELLOW));
		}
	}

	private static void triggerBreakdownReaction(ServerLevel level, AbstractVillager villager, ServerPlayer tradingPlayer) {
		RandomSource random = level.getRandom();

		// Panicked angry/hurt villager sounds
		level.playSound(
				null,
				villager.getX(),
				villager.getY(),
				villager.getZ(),
				SoundEvents.VILLAGER_NO,
				SoundSource.NEUTRAL,
				1.0F,
				1.15F + random.nextFloat() * 0.25F
		);
		level.playSound(
				null,
				villager.getX(),
				villager.getY(),
				villager.getZ(),
				SoundEvents.VILLAGER_HURT,
				SoundSource.NEUTRAL,
				0.9F,
				1.20F + random.nextFloat() * 0.30F
		);

		// Plenty of ANGRY_VILLAGER particles around the villager's head
		level.sendParticles(
				ParticleTypes.ANGRY_VILLAGER,
				villager.getX(),
				villager.getEyeY() + 0.2,
				villager.getZ(),
				14,
				0.45,
				0.35,
				0.45,
				0.05
		);

		// Angry head-shake animation
		villager.setUnhappyCounter(40);

		// Small hop in place + brief panic scurry (do not interfere if currently in Mode 2)
		if (!HighSpeedEscapeHandler.isEscaping(villager)) {
			if (villager.onGround() || villager.getDeltaMovement().y < 0.1) {
				double jitterX = (random.nextDouble() - 0.5) * 0.20;
				double jitterZ = (random.nextDouble() - 0.5) * 0.20;
				villager.setDeltaMovement(jitterX, 0.42, jitterZ);
				villager.needsSync = true;
			}

			villager.addEffect(new MobEffectInstance(MobEffects.SPEED, PANIC_DURATION_TICKS, 1, false, false, false));
			ACTIVE_PANICS.put(villager.getUUID(), new ActivePanicState(level.dimension(), PANIC_DURATION_TICKS));
			runPanicStep(level, villager);
		}

		// Random English protest line in chat
		String protest = PROTEST_LINES.get(random.nextInt(PROTEST_LINES.size()));
		Component protestMessage = Component.literal(protest).withStyle(ChatFormatting.RED);
		sendNearbyChat(level, villager.position(), tradingPlayer, protestMessage);
	}

	private static void runPanicStep(ServerLevel level, AbstractVillager villager) {
		Vec3 targetPos = DefaultRandomPos.getPos(villager, 5, 3);
		if (targetPos != null) {
			villager.getNavigation().moveTo(targetPos.x, targetPos.y, targetPos.z, 0.95);
			if (villager instanceof Villager brainVillager) {
				brainVillager.getBrain().eraseMemory(MemoryModuleType.PATH);
				brainVillager.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(targetPos, 0.95F, 0));
			}
		}
		if (villager.onGround() && level.getRandom().nextFloat() < 0.40F) {
			Vec3 vel = villager.getDeltaMovement();
			villager.setDeltaMovement(vel.x, 0.36, vel.z);
			villager.needsSync = true;
		}
	}

	private static void awardFreeloaderMilestone(ServerLevel level, AbstractVillager villager, ServerPlayer player) {
		// Brief dramatic thunder crack
		level.playSound(
				null,
				villager.getX(),
				villager.getY(),
				villager.getZ(),
				SoundEvents.LIGHTNING_BOLT_THUNDER,
				SoundSource.WEATHER,
				0.75F,
				1.35F
		);

		// Grant the custom "VASA Honorary Freeloader" advancement automatically
		AdvancementHolder holder = level.getServer().getAdvancements().get(VASA_ADVANCEMENT_ID);
		if (holder != null) {
			AdvancementProgress progress = player.getAdvancements().getOrStartProgress(holder);
			if (!progress.isDone()) {
				for (String criterion : progress.getRemainingCriteria()) {
					player.getAdvancements().award(holder, criterion);
				}
			}
		}
	}

	private static void triggerVillageChainReaction(
			ServerLevel level,
			AbstractVillager primaryVillager,
			Vec3 origin,
			Entity threatEntity
	) {
		long gameTime = level.getGameTime();
		double radiusSq = CHAIN_REACTION_RADIUS * CHAIN_REACTION_RADIUS;
		AABB searchBox = primaryVillager.getBoundingBox().inflate(CHAIN_REACTION_RADIUS);

		List<AbstractVillager> nearbyVillagers = level.getEntitiesOfClass(
				AbstractVillager.class,
				searchBox,
				other -> other != primaryVillager
						&& other.isAlive()
						&& other.distanceToSqr(origin) <= radiusSq
						&& !HighSpeedEscapeHandler.isEscaping(other)
						&& !isOnEscapeCooldown(other.getUUID(), gameTime)
		);

		RandomSource random = level.getRandom();
		for (AbstractVillager neighbor : nearbyVillagers) {
			if (random.nextFloat() < CHAIN_REACTION_CHANCE) {
				double neighborDistance = HighSpeedEscapeHandler.MIN_NORMAL_DISTANCE
						+ random.nextDouble() * (HighSpeedEscapeHandler.EXTRA_NORMAL_DISTANCE * 0.75);
				triggerHighSpeedEscapeMode(level, neighbor, threatEntity, neighborDistance, false, false);
			}
		}
	}

	/**
	 * Computes a normalized horizontal vector strictly away from {@code threatEntity},
	 * or a random horizontal unit vector if there is no attacker entity.
	 */
	private static double[] computeEscapeDirection(
			AbstractVillager villager,
			Entity threatEntity,
			boolean addScatterJitter,
			RandomSource random
	) {
		double dx;
		double dz;

		if (threatEntity != null) {
			dx = villager.getX() - threatEntity.getX();
			dz = villager.getZ() - threatEntity.getZ();
			double lenSq = dx * dx + dz * dz;
			if (lenSq > 1.0E-4) {
				double len = Math.sqrt(lenSq);
				dx /= len;
				dz /= len;
			} else {
				Vec3 look = threatEntity.getLookAngle();
				double lookLenSq = look.x * look.x + look.z * look.z;
				if (lookLenSq > 1.0E-4) {
					double lookLen = Math.sqrt(lookLenSq);
					dx = look.x / lookLen;
					dz = look.z / lookLen;
				} else {
					double angle = random.nextDouble() * Math.PI * 2.0;
					dx = Math.cos(angle);
					dz = Math.sin(angle);
				}
			}
		} else {
			double angle = random.nextDouble() * Math.PI * 2.0;
			dx = Math.cos(angle);
			dz = Math.sin(angle);
		}

		if (addScatterJitter) {
			double jitter = (random.nextDouble() * 2.0 - 1.0) * CHAIN_JITTER_RADIANS;
			return HighSpeedEscapeHandler.rotateHorizontal(dx, dz, jitter);
		}

		return new double[]{dx, dz};
	}

	private static void sendNearbyOrBroadcast(
			ServerLevel level,
			Vec3 origin,
			Entity threatEntity,
			Component message,
			boolean broadcastAll
	) {
		if (broadcastAll) {
			level.getServer().getPlayerList().broadcastSystemMessage(message, false);
		} else {
			sendNearbyChat(level, origin, threatEntity instanceof ServerPlayer sp ? sp : null, message);
		}
	}

	private static void sendNearbyChat(ServerLevel level, Vec3 origin, ServerPlayer primaryPlayer, Component message) {
		Set<UUID> notified = new HashSet<>();
		if (primaryPlayer != null) {
			primaryPlayer.sendSystemMessage(message);
			notified.add(primaryPlayer.getUUID());
		}
		for (ServerPlayer player : level.players()) {
			if (!notified.contains(player.getUUID()) && player.distanceToSqr(origin) <= NEARBY_CHAT_RANGE_SQ) {
				player.sendSystemMessage(message);
			}
		}
	}

	private static int incrementTotalTrades(UUID playerId, UUID villagerId) {
		Map<UUID, Integer> villagerMap = PLAYER_VILLAGER_COUNTS.computeIfAbsent(playerId, k -> new HashMap<>());
		int nextCount = villagerMap.getOrDefault(villagerId, 0) + 1;
		villagerMap.put(villagerId, nextCount);
		return nextCount;
	}

	private static boolean isOnEscapeCooldown(UUID villagerId, long gameTime) {
		Long until = ESCAPE_COOLDOWNS.get(villagerId);
		return until != null && until > gameTime;
	}

	private static final class ActivePanicState {
		final ResourceKey<Level> dimension;
		int ticksLeft;

		ActivePanicState(ResourceKey<Level> dimension, int ticksLeft) {
			this.dimension = dimension;
			this.ticksLeft = ticksLeft;
		}
	}
}
