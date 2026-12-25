package com.villagertroll.prank;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Dedicated controller for Mode 2 (High-Speed Ground Escape).
 * <p>
 * Runs directly before {@link net.minecraft.world.entity.LivingEntity#travel(Vec3)} via
 * {@code MobMixin} while vanilla Brain/Navigation/MoveControl/LookControl are suppressed,
 * eliminating AI fighting and yaw/velocity jitter.
 */
public final class HighSpeedEscapeHandler {
	// Distance rules: 4% rare extreme escape (200-260 blocks), 96% normal escape (40-150 blocks)
	public static final float RARE_EXTREME_CHANCE = 0.04F;
	public static final double MIN_EXTREME_DISTANCE = 200.0;
	public static final double EXTRA_EXTREME_DISTANCE = 60.0;
	public static final double MIN_NORMAL_DISTANCE = 40.0;
	public static final double EXTRA_NORMAL_DISTANCE = 110.0;

	// Movement & animation tuning (strictly grounded - never rockets skyward)
	private static final int SPEED_EFFECT_AMPLIFIER = 8;
	private static final int SPEED_EFFECT_REFRESH_TICKS = 15;
	private static final int SPEED_EFFECT_DURATION_TICKS = 35;
	private static final double TARGET_GROUND_SPEED = 0.92;
	private static final double TARGET_WATER_SPEED = 0.70;
	private static final double HEADING_LERP_FACTOR = 0.28;
	private static final double VELOCITY_LERP_FACTOR = 0.45;
	private static final float YAW_LERP_FACTOR = 0.35F;

	// Clean ground step-up / auto-vault hop velocities
	private static final double LEDGE_HOP_Y = 0.44;
	private static final double FENCE_VAULT_Y = 0.50;
	private static final double MAX_ALLOWED_UPWARD_Y = 0.50;

	// Fan-ray lookahead (3-5 blocks ahead) and hysteresis direction lock
	private static final double[] FAN_ANGLES_RAD = {
			0.0,
			Math.toRadians(25.0),
			-Math.toRadians(25.0),
			Math.toRadians(50.0),
			-Math.toRadians(50.0),
			Math.toRadians(75.0),
			-Math.toRadians(75.0),
			Math.toRadians(105.0),
			-Math.toRadians(105.0)
	};
	private static final double[] RAY_SAMPLE_DISTANCES = {1.0, 1.75, 2.5, 3.25, 4.0, 4.75};
	private static final double SHOULDER_HALF_WIDTH = 0.32;
	private static final int DETOUR_LOCK_TICKS = 12;
	private static final double DETOUR_ANGLE_THRESHOLD_COS = Math.cos(Math.toRadians(15.0));

	// Anti-stuck checkpoint every 10 ticks: < 1.5 blocks triggers a 15-tick +/-90 deg flank
	private static final int STUCK_CHECK_INTERVAL_TICKS = 10;
	private static final double MIN_CHECKPOINT_PROGRESS = 1.5;
	private static final int UNSTUCK_FLANK_LOCK_TICKS = 15;

	private static final Map<UUID, HighSpeedEscapeState> ACTIVE_ESCAPES = new HashMap<>();

	private HighSpeedEscapeHandler() {
	}

	public static void reset() {
		ACTIVE_ESCAPES.clear();
	}

	public static boolean isEscaping(AbstractVillager villager) {
		return ACTIVE_ESCAPES.containsKey(villager.getUUID());
	}

	/**
	 * Keeps the frantic SPEED animation alive if an already-escaping villager is hit again.
	 */
	public static void refreshActiveEscape(AbstractVillager villager) {
		if (isEscaping(villager)) {
			villager.addEffect(new MobEffectInstance(
					MobEffects.SPEED,
					SPEED_EFFECT_DURATION_TICKS,
					SPEED_EFFECT_AMPLIFIER,
					false,
					false,
					true
			));
		}
	}

	/**
	 * Starts Mode 2 (High-Speed Ground Escape) for a villager along the normalized horizontal
	 * direction {@code (baseDirX, baseDirZ)} for {@code targetDistance} blocks from its start point.
	 */
	public static void startEscape(
			ServerLevel level,
			AbstractVillager villager,
			double baseDirX,
			double baseDirZ,
			double targetDistance
	) {
		RandomSource random = level.getRandom();
		Vec3 origin = villager.position();

		// Clear competing vanilla navigation and Brain targets immediately
		suppressVanillaMovement(villager);

		// Panicked escape sounds + initial dust burst
		level.playSound(
				null,
				origin.x,
				origin.y,
				origin.z,
				SoundEvents.VILLAGER_DEATH,
				SoundSource.NEUTRAL,
				1.15F,
				1.45F + random.nextFloat() * 0.20F
		);
		level.playSound(
				null,
				origin.x,
				origin.y,
				origin.z,
				SoundEvents.VILLAGER_NO,
				SoundSource.NEUTRAL,
				1.10F,
				1.30F + random.nextFloat() * 0.20F
		);

		level.sendParticles(ParticleTypes.CLOUD, origin.x, origin.y + 0.15, origin.z, 20, 0.40, 0.15, 0.40, 0.07);
		level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, origin.x, origin.y + 0.15, origin.z, 12, 0.35, 0.15, 0.35, 0.04);
		level.sendParticles(ParticleTypes.ANGRY_VILLAGER, origin.x, villager.getEyeY() + 0.2, origin.z, 10, 0.35, 0.25, 0.35, 0.04);
		villager.setUnhappyCounter(60);

		// High-level SPEED effect for frantic leg animation
		villager.addEffect(new MobEffectInstance(
				MobEffects.SPEED,
				SPEED_EFFECT_DURATION_TICKS,
				SPEED_EFFECT_AMPLIFIER,
				false,
				false,
				true
		));

		// Generous safety timeout cap proportional to target distance (so 200-260 block sprints always complete)
		int maxSafetyTicks = Math.max(400, (int) Math.ceil(targetDistance * 4.5) + 200);
		float initialYaw = directionToYaw(baseDirX, baseDirZ);
		int initialTurnSign = random.nextBoolean() ? 1 : -1;

		HighSpeedEscapeState state = new HighSpeedEscapeState(
				level.dimension(),
				baseDirX,
				baseDirZ,
				origin.x,
				origin.z,
				targetDistance,
				maxSafetyTicks,
				initialYaw,
				initialTurnSign
		);
		ACTIVE_ESCAPES.put(villager.getUUID(), state);

		// Align initial orientation and push immediately on activation
		villager.setYRot(initialYaw);
		villager.setYHeadRot(initialYaw);
		villager.setYBodyRot(initialYaw);
		Vec3 initialVel = villager.getDeltaMovement();
		villager.setDeltaMovement(
				baseDirX * TARGET_GROUND_SPEED,
				Math.min(initialVel.y, MAX_ALLOWED_UPWARD_Y),
				baseDirZ * TARGET_GROUND_SPEED
		);
		villager.needsSync = true;
	}

	/**
	 * Executes one server tick of Mode 2 directly inside {@code Mob.serverAiStep()} (before physics
	 * {@code travel()}), suppressing vanilla AI movement and steering smoothly around obstacles.
	 */
	public static void tickEscape(ServerLevel level, AbstractVillager villager) {
		HighSpeedEscapeState state = ACTIVE_ESCAPES.get(villager.getUUID());
		if (state == null) {
			return;
		}
		if (!villager.isAlive() || !state.dimension.equals(level.dimension())) {
			finishEscape(villager);
			return;
		}

		// Suppress competing vanilla navigation / move inputs on every tick
		suppressVanillaMovement(villager);
		state.ticksElapsed++;
		if (state.hopCooldownTicks > 0) {
			state.hopCooldownTicks--;
		}

		double curX = villager.getX();
		double curY = villager.getY();
		double curZ = villager.getZ();

		// True horizontal distance from start point (never cut short by a tiny tick timer)
		double netHorizontalDist = Math.hypot(curX - state.startX, curZ - state.startZ);
		if (netHorizontalDist >= state.targetDistance || state.ticksElapsed >= state.maxSafetyTicks) {
			finishEscape(villager);
			return;
		}

		// Keep high-level SPEED effect active until the escape finishes
		if (state.ticksElapsed % SPEED_EFFECT_REFRESH_TICKS == 0) {
			villager.addEffect(new MobEffectInstance(
					MobEffects.SPEED,
					SPEED_EFFECT_DURATION_TICKS,
					SPEED_EFFECT_AMPLIFIER,
					false,
					false,
					true
			));
		}

		boolean triggeredUnstuckHop = false;

		// 1. Anti-Stuck Recovery: check net horizontal progress every 10 ticks
		if (state.ticksElapsed - state.lastCheckpointTick >= STUCK_CHECK_INTERVAL_TICKS) {
			double checkpointProgress = Math.hypot(curX - state.checkpointX, curZ - state.checkpointZ);
			state.checkpointX = curX;
			state.checkpointZ = curZ;
			state.lastCheckpointTick = state.ticksElapsed;

			if (checkpointProgress < MIN_CHECKPOINT_PROGRESS) {
				state.consecutiveStuckCheckpoints++;
				engageUnstuckFlank(level, villager, state);
				triggeredUnstuckHop = true;
			} else {
				state.consecutiveStuckCheckpoints = 0;
			}
		}

		// 2. Smooth Fan-Ray Lookahead + Direction Lock / Hysteresis
		if (state.unstuckLockTicks > 0) {
			state.unstuckLockTicks--;
			// Only break an unstuck flank early if a solid wall appears right in front of it
			if (isImmediateHardWall(level, curX, curY, curZ, state.targetDirX, state.targetDirZ)) {
				state.preferredTurnSign = -state.preferredTurnSign;
				double[] flipped = rotateHorizontal(state.baseDirX, state.baseDirZ, state.preferredTurnSign * Math.PI * 0.5);
				state.targetDirX = flipped[0];
				state.targetDirZ = flipped[1];
			}
		} else {
			boolean mustReevaluate = state.detourLockTicks <= 0
					|| isImmediateHardWall(level, curX, curY, curZ, state.targetDirX, state.targetDirZ);

			if (state.detourLockTicks > 0) {
				state.detourLockTicks--;
			}

			if (mustReevaluate) {
				chooseBestFanDirection(level, curX, curY, curZ, state);
			}
		}

		// 3. Smooth Heading Interpolation (lerp) to eliminate snapping and jitter
		double lerpedX = Mth.lerp(HEADING_LERP_FACTOR, state.moveDirX, state.targetDirX);
		double lerpedZ = Mth.lerp(HEADING_LERP_FACTOR, state.moveDirZ, state.targetDirZ);
		double lerpedLen = Math.hypot(lerpedX, lerpedZ);
		if (lerpedLen > 1.0E-4) {
			state.moveDirX = lerpedX / lerpedLen;
			state.moveDirZ = lerpedZ / lerpedLen;
		} else {
			double[] turn = rotateHorizontal(state.moveDirX, state.moveDirZ, state.preferredTurnSign * Math.PI * 0.5);
			state.moveDirX = turn[0];
			state.moveDirZ = turn[1];
		}

		// 4. Clean Step-Up / Auto-Vault over 1-block hills, dirt ledges, slabs, and fences
		Vec3 currentVel = villager.getDeltaMovement();
		double desiredSpeed = villager.isInWater() ? TARGET_WATER_SPEED : TARGET_GROUND_SPEED;
		double desiredVx = state.moveDirX * desiredSpeed;
		double desiredVz = state.moveDirZ * desiredSpeed;

		double nextVx = Mth.lerp(VELOCITY_LERP_FACTOR, currentVel.x, desiredVx);
		double nextVz = Mth.lerp(VELOCITY_LERP_FACTOR, currentVel.z, desiredVz);
		double nextVy = Math.min(currentVel.y, MAX_ALLOWED_UPWARD_Y);

		if (villager.isInWater()) {
			// Stay buoyant across rivers/ponds without sinking or stalling
			nextVy = Math.max(nextVy, 0.08);
		} else {
			double hopY = computeStepUpHop(level, villager, state, triggeredUnstuckHop);
			if (hopY > 0.0) {
				nextVy = hopY;
				// Preserve full horizontal speed cleanly across the hop so momentum isn't lost
				nextVx = desiredVx;
				nextVz = desiredVz;
				state.hopCooldownTicks = 4;
			}
		}

		// 5. Smoothly align villager facing/yaw with actual movement direction
		float desiredYaw = directionToYaw(state.moveDirX, state.moveDirZ);
		state.smoothedYaw = Mth.rotLerp(YAW_LERP_FACTOR, state.smoothedYaw, desiredYaw);
		villager.setYRot(state.smoothedYaw);
		villager.setYHeadRot(state.smoothedYaw);
		villager.setYBodyRot(state.smoothedYaw);

		villager.setDeltaMovement(nextVx, nextVy, nextVz);
		villager.needsSync = true;

		// 6. Visual & audio polish: dust trail + periodic angry particles and panicked sounds
		level.sendParticles(ParticleTypes.CLOUD, curX, curY + 0.1, curZ, 4, 0.24, 0.08, 0.24, 0.04);
		level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, curX, curY + 0.1, curZ, 2, 0.18, 0.08, 0.18, 0.02);

		if (state.ticksElapsed % 10 == 0) {
			level.sendParticles(ParticleTypes.ANGRY_VILLAGER, curX, villager.getEyeY() + 0.2, curZ, 2, 0.25, 0.2, 0.25, 0.02);
		}
		if (state.ticksElapsed % 22 == 0) {
			level.playSound(
					null,
					curX,
					curY,
					curZ,
					SoundEvents.VILLAGER_HURT,
					SoundSource.NEUTRAL,
					0.85F,
					1.35F + level.getRandom().nextFloat() * 0.25F
			);
		}
	}

	/**
	 * Periodically prunes stale entries for villagers that unloaded or were removed.
	 */
	public static void cleanupLevel(ServerLevel level) {
		if (ACTIVE_ESCAPES.isEmpty() || level.getGameTime() % 40L != 0L) {
			return;
		}
		Iterator<Map.Entry<UUID, HighSpeedEscapeState>> it = ACTIVE_ESCAPES.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, HighSpeedEscapeState> entry = it.next();
			if (!entry.getValue().dimension.equals(level.dimension())) {
				continue;
			}
			Entity entity = level.getEntity(entry.getKey());
			if (!(entity instanceof AbstractVillager villager) || !villager.isAlive()) {
				it.remove();
			}
		}
	}

	private static void finishEscape(AbstractVillager villager) {
		ACTIVE_ESCAPES.remove(villager.getUUID());
		villager.removeEffect(MobEffects.SPEED);
		villager.getNavigation().stop();
	}

	private static void suppressVanillaMovement(AbstractVillager villager) {
		villager.getNavigation().stop();
		villager.setZza(0.0F);
		villager.setXxa(0.0F);
		villager.setJumping(false);
		if (villager instanceof Villager brainVillager) {
			Brain<Villager> brain = brainVillager.getBrain();
			brain.eraseMemory(MemoryModuleType.PATH);
			brain.eraseMemory(MemoryModuleType.WALK_TARGET);
			brain.eraseMemory(MemoryModuleType.LOOK_TARGET);
			brain.eraseMemory(MemoryModuleType.INTERACTION_TARGET);
		}
	}

	/**
	 * Evaluates a fan of rays (0, +/-25, +/-50, +/-75, +/-105 degrees) 3-5 blocks ahead,
	 * picks the highest-scoring clear heading with turn-sign hysteresis, and locks detours
	 * for 12 ticks to prevent oscillation.
	 */
	private static void chooseBestFanDirection(
			ServerLevel level,
			double curX,
			double curY,
			double curZ,
			HighSpeedEscapeState state
	) {
		double bestScore = Double.NEGATIVE_INFINITY;
		double bestDirX = state.baseDirX;
		double bestDirZ = state.baseDirZ;
		double bestAngleOffset = 0.0;

		for (double angleOffset : FAN_ANGLES_RAD) {
			double[] cand = angleOffset == 0.0
					? new double[]{state.baseDirX, state.baseDirZ}
					: rotateHorizontal(state.baseDirX, state.baseDirZ, angleOffset);

			double score = evaluateRay(level, curX, curY, curZ, cand[0], cand[1]);

			// Mild preference for staying closer to the primary escape heading
			score -= Math.abs(angleOffset) * 2.2;

			// Direction hysteresis: strongly favor keeping the same turn sign when steering off-center
			if (angleOffset != 0.0) {
				int sign = angleOffset > 0.0 ? 1 : -1;
				if (sign == state.preferredTurnSign) {
					score += 2.6;
				}
			}

			// Slight continuity bonus for staying close to the current movement vector
			double alignmentWithCurrent = cand[0] * state.moveDirX + cand[1] * state.moveDirZ;
			score += alignmentWithCurrent * 1.4;

			if (score > bestScore) {
				bestScore = score;
				bestDirX = cand[0];
				bestDirZ = cand[1];
				bestAngleOffset = angleOffset;
			}
		}

		state.targetDirX = bestDirX;
		state.targetDirZ = bestDirZ;

		// Commit detour lock for 12 ticks when steering noticeably off the main heading
		double dotBase = bestDirX * state.baseDirX + bestDirZ * state.baseDirZ;
		if (dotBase < DETOUR_ANGLE_THRESHOLD_COS) {
			state.detourLockTicks = DETOUR_LOCK_TICKS;
			if (bestAngleOffset != 0.0) {
				state.preferredTurnSign = bestAngleOffset > 0.0 ? 1 : -1;
			}
		}
	}

	/**
	 * Evaluates clearance along a single ray up to ~4.75 blocks ahead (with shoulder-width probes),
	 * tracking terrain elevation changes while penalizing walls, fences, trees, water/lava, and cliffs.
	 */
	private static double evaluateRay(
			ServerLevel level,
			double startX,
			double startY,
			double startZ,
			double dirX,
			double dirZ
	) {
		double score = 0.0;
		int simY = Mth.floor(startY + 0.1);
		double perpX = -dirZ * SHOULDER_HALF_WIDTH;
		double perpZ = dirX * SHOULDER_HALF_WIDTH;

		for (double dist : RAY_SAMPLE_DISTANCES) {
			double sx = startX + dirX * dist;
			double sz = startZ + dirZ * dist;
			BlockPos centerPos = BlockPos.containing(sx, simY, sz);
			if (!level.isLoaded(centerPos)) {
				// Allow smooth continuation near loaded chunk edges
				score += 1.0;
				continue;
			}

			// Evaluate center plus left/right shoulder width so 0.6-wide hitbox clears trees & fences
			double centerObstacleHeight = getCombinedObstacleHeight(level, sx, simY, sz, perpX, perpZ);

			if (centerObstacleHeight <= 0.05) {
				// Foot space is open: verify head clearance and check floor/hazards/cliffs
				if (isAnyShoulderBlocked(level, sx, simY + 1, sz, perpX, perpZ)) {
					// Low ceiling / overhanging tree branches
					score -= 10.0 / (0.5 + dist);
					break;
				}

				if (isHazardousBlockOrFluid(level, centerPos) || isHazardousBlockOrFluid(level, centerPos.below())) {
					score -= 30.0 / (0.6 + dist * 0.4);
					break;
				}
				if (isWater(level, centerPos) || isWater(level, centerPos.below())) {
					score -= 11.0 / (0.8 + dist * 0.3);
					// Continue slightly penalized so water is still selectable if no dry route exists
					continue;
				}

				int drop = findGroundDropDepth(level, centerPos, 4);
				if (drop < 0) {
					// Dangerous cliff / ravine drop (>= 4 blocks)
					score -= 18.0 / (0.6 + dist * 0.35);
					break;
				} else if (drop > 0) {
					simY -= drop;
					score += (1.8 - drop * 0.25);
				} else {
					// Clean flat walkable ground
					score += 2.2;
				}
			} else if (centerObstacleHeight <= 1.05) {
				// 1-block climbable hill, dirt ledge, slab, or stairs
				if (!isAnyShoulderBlocked(level, sx, simY + 1, sz, perpX, perpZ)
						&& !isAnyShoulderBlocked(level, sx, simY + 2, sz, perpX, perpZ)) {
					BlockPos steppedPos = centerPos.above();
					if (isHazardousBlockOrFluid(level, steppedPos)) {
						score -= 28.0 / (0.6 + dist * 0.4);
						break;
					}
					simY += 1;
					score += 1.25;
				} else {
					// 2+ block solid wall / house / tree trunk
					score -= 12.0 / (0.45 + dist * 0.5);
					break;
				}
			} else if (centerObstacleHeight <= 1.55) {
				// Fence / cobble wall (vaultable, but prefer steering around open ground when available)
				if (!isAnyShoulderBlocked(level, sx, simY + 2, sz, perpX, perpZ)
						&& !isAnyShoulderBlocked(level, sx, simY + 3, sz, perpX, perpZ)) {
					score -= 3.2;
					simY += 1;
				} else {
					score -= 12.0 / (0.45 + dist * 0.5);
					break;
				}
			} else {
				// Solid wall / tall obstruction
				score -= 12.0 / (0.45 + dist * 0.5);
				break;
			}
		}

		return score;
	}

	/**
	 * Anti-stuck recovery triggered when net horizontal progress over 10 ticks is < 1.5 blocks:
	 * evaluates +/-90 degree flanks (and +/-135 degrees if repeatedly cornered) and commits for 15 ticks.
	 */
	private static void engageUnstuckFlank(ServerLevel level, AbstractVillager villager, HighSpeedEscapeState state) {
		double curX = villager.getX();
		double curY = villager.getY();
		double curZ = villager.getZ();

		double flankAngle = state.consecutiveStuckCheckpoints >= 3
				? Math.toRadians(135.0)
				: Math.toRadians(90.0);

		double[] leftFlank = rotateHorizontal(state.targetDirX, state.targetDirZ, flankAngle);
		double[] rightFlank = rotateHorizontal(state.targetDirX, state.targetDirZ, -flankAngle);

		double leftScore = evaluateRay(level, curX, curY, curZ, leftFlank[0], leftFlank[1]);
		double rightScore = evaluateRay(level, curX, curY, curZ, rightFlank[0], rightFlank[1]);

		// Alternate turn side if stuck repeatedly on similar scores so the villager never loops in a corner
		if (state.consecutiveStuckCheckpoints >= 2 && Math.abs(leftScore - rightScore) < 2.0) {
			state.preferredTurnSign = -state.preferredTurnSign;
			double[] chosen = state.preferredTurnSign > 0 ? leftFlank : rightFlank;
			state.targetDirX = chosen[0];
			state.targetDirZ = chosen[1];
		} else if (leftScore >= rightScore) {
			state.preferredTurnSign = 1;
			state.targetDirX = leftFlank[0];
			state.targetDirZ = leftFlank[1];
		} else {
			state.preferredTurnSign = -1;
			state.targetDirX = rightFlank[0];
			state.targetDirZ = rightFlank[1];
		}

		state.unstuckLockTicks = UNSTUCK_FLANK_LOCK_TICKS;
		state.detourLockTicks = 0;
	}

	/**
	 * Computes a clean grounded hop velocity (~0.44-0.50 Y) when a climbable 1-block ledge,
	 * hill, slab, or fence blocks the villager's path while the space above it is clear.
	 * Returns {@code 0.0} when no hop should occur (never stacks mid-air jumps).
	 */
	private static double computeStepUpHop(
			ServerLevel level,
			AbstractVillager villager,
			HighSpeedEscapeState state,
			boolean triggeredUnstuckHop
	) {
		if (!villager.onGround() || state.hopCooldownTicks > 0) {
			return 0.0;
		}
		if (triggeredUnstuckHop) {
			return LEDGE_HOP_Y;
		}

		double curX = villager.getX();
		double curY = villager.getY();
		double curZ = villager.getZ();
		int footY = Mth.floor(curY + 0.1);
		double perpX = -state.moveDirZ * 0.25;
		double perpZ = state.moveDirX * 0.25;

		// Probe closely ahead (0.85 and 1.35 blocks) for climbable ledges/fences
		double[] checkDists = {0.85, 1.35};
		for (double dist : checkDists) {
			double ax = curX + state.moveDirX * dist;
			double az = curZ + state.moveDirZ * dist;
			BlockPos pos = BlockPos.containing(ax, footY, az);
			if (!level.isLoaded(pos)) {
				continue;
			}

			double obstacleHeight = getCombinedObstacleHeight(level, ax, footY, az, perpX, perpZ);
			if (obstacleHeight > 0.55 && obstacleHeight <= 1.05) {
				// 1-block hill/ledge: hop cleanly only if the 2 blocks above it are clear
				if (!isAnyShoulderBlocked(level, ax, footY + 1, az, perpX, perpZ)
						&& !isAnyShoulderBlocked(level, ax, footY + 2, az, perpX, perpZ)) {
					return LEDGE_HOP_Y;
				}
			} else if (obstacleHeight > 1.05 && obstacleHeight <= 1.55) {
				// 1.5-block fence/wall: single clean vault hop if space above is clear
				if (!isAnyShoulderBlocked(level, ax, footY + 2, az, perpX, perpZ)
						&& !isAnyShoulderBlocked(level, ax, footY + 3, az, perpX, perpZ)) {
					return FENCE_VAULT_Y;
				}
			}
		}

		// Fallback when actual horizontal collision occurred against a climbable obstacle
		if (villager.horizontalCollision) {
			BlockPos ahead = BlockPos.containing(curX + state.moveDirX * 0.85, footY, curZ + state.moveDirZ * 0.85);
			if (level.isLoaded(ahead) && !isSolidBlock(level, ahead.above(2))) {
				return LEDGE_HOP_Y;
			}
		}

		return 0.0;
	}

	private static boolean isImmediateHardWall(
			ServerLevel level,
			double curX,
			double curY,
			double curZ,
			double dirX,
			double dirZ
	) {
		int footY = Mth.floor(curY + 0.1);
		double ax = curX + dirX * 1.25;
		double az = curZ + dirZ * 1.25;
		BlockPos ahead = BlockPos.containing(ax, footY, az);
		if (!level.isLoaded(ahead)) {
			return false;
		}
		if (isHazardousBlockOrFluid(level, ahead) || isHazardousBlockOrFluid(level, ahead.below())) {
			return true;
		}
		// Hard wall: head level blocked (tree trunk, house wall, 2+ block cliff)
		return isSolidBlock(level, ahead.above());
	}

	private static double getCombinedObstacleHeight(
			ServerLevel level,
			double x,
			int y,
			double z,
			double perpX,
			double perpZ
	) {
		double centerH = getCollisionHeight(level, BlockPos.containing(x, y, z));
		double leftH = getCollisionHeight(level, BlockPos.containing(x + perpX, y, z + perpZ));
		double rightH = getCollisionHeight(level, BlockPos.containing(x - perpX, y, z - perpZ));
		return Math.max(centerH, Math.max(leftH, rightH));
	}

	private static boolean isAnyShoulderBlocked(
			ServerLevel level,
			double x,
			int y,
			double z,
			double perpX,
			double perpZ
	) {
		return isSolidBlock(level, BlockPos.containing(x, y, z))
				|| isSolidBlock(level, BlockPos.containing(x + perpX, y, z + perpZ))
				|| isSolidBlock(level, BlockPos.containing(x - perpX, y, z - perpZ));
	}

	private static int findGroundDropDepth(ServerLevel level, BlockPos feetPos, int maxSafeDrop) {
		for (int drop = 0; drop < maxSafeDrop; drop++) {
			BlockPos floorPos = feetPos.below(drop + 1);
			if (!level.isLoaded(floorPos)) {
				return drop;
			}
			if (isHazardousBlockOrFluid(level, floorPos)) {
				return -1;
			}
			if (isSolidBlock(level, floorPos)) {
				return drop;
			}
		}
		return -1;
	}

	private static double getCollisionHeight(ServerLevel level, BlockPos pos) {
		if (!level.isLoaded(pos)) {
			return 0.0;
		}
		BlockState state = level.getBlockState(pos);
		VoxelShape shape = state.getCollisionShape(level, pos);
		return shape.isEmpty() ? 0.0 : shape.max(Direction.Axis.Y);
	}

	private static boolean isSolidBlock(ServerLevel level, BlockPos pos) {
		if (!level.isLoaded(pos)) {
			return false;
		}
		return !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
	}

	private static boolean isWater(ServerLevel level, BlockPos pos) {
		if (!level.isLoaded(pos)) {
			return false;
		}
		return level.getFluidState(pos).is(FluidTags.WATER);
	}

	private static boolean isHazardousBlockOrFluid(ServerLevel level, BlockPos pos) {
		if (!level.isLoaded(pos)) {
			return false;
		}
		FluidState fluid = level.getFluidState(pos);
		if (fluid.is(FluidTags.LAVA)) {
			return true;
		}
		BlockState state = level.getBlockState(pos);
		return state.is(Blocks.FIRE)
				|| state.is(Blocks.SOUL_FIRE)
				|| state.is(Blocks.CAMPFIRE)
				|| state.is(Blocks.SOUL_CAMPFIRE)
				|| state.is(Blocks.MAGMA_BLOCK)
				|| state.is(Blocks.CACTUS)
				|| state.is(Blocks.SWEET_BERRY_BUSH)
				|| state.is(Blocks.POWDER_SNOW);
	}

	private static float directionToYaw(double dirX, double dirZ) {
		return (float) Math.toDegrees(Math.atan2(-dirX, dirZ));
	}

	public static double[] rotateHorizontal(double x, double z, double radians) {
		double cos = Math.cos(radians);
		double sin = Math.sin(radians);
		return new double[]{x * cos - z * sin, x * sin + z * cos};
	}
}
