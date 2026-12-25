package com.villagertroll.prank;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Dedicated per-villager runtime state for Mode 2 (High-Speed Ground Escape).
 * Completely isolated from Mode 1 (Accelerated Vanilla Flee).
 */
public final class HighSpeedEscapeState {
	public final ResourceKey<Level> dimension;

	/** Primary normalized horizontal escape heading away from the threat. */
	public final double baseDirX;
	public final double baseDirZ;

	/** Starting horizontal coordinates used to track true net escape distance. */
	public final double startX;
	public final double startZ;

	/** Target horizontal distance from start (40-150 blocks, or 200-260 on the 4% rare trigger). */
	public final double targetDistance;

	/** Generous safety cap in ticks so an impossibly boxed-in entity never loops forever. */
	public final int maxSafetyTicks;

	/** Committed desired heading (locked during obstacle detours and unstuck flanks). */
	public double targetDirX;
	public double targetDirZ;

	/** Smoothly interpolated actual horizontal movement heading applied each tick. */
	public double moveDirX;
	public double moveDirZ;

	/** Smoothly interpolated yaw angle (degrees) matching movement direction. */
	public float smoothedYaw;

	/** Turn direction bias (+1 = left/CCW, -1 = right/CW) for hysteresis around obstacles. */
	public int preferredTurnSign;

	/** Remaining ticks to hold a committed obstacle-avoidance detour angle (10-15 ticks). */
	public int detourLockTicks;

	/** Remaining ticks to hold a +/-90 degree unstuck flank maneuver (15 ticks). */
	public int unstuckLockTicks;

	/** Tick counter and 10-tick anti-stuck progress checkpoint. */
	public int ticksElapsed;
	public int lastCheckpointTick;
	public double checkpointX;
	public double checkpointZ;
	public int consecutiveStuckCheckpoints;

	/** Cooldown (in ticks) between ground hops so entities stay grounded and never fly upward. */
	public int hopCooldownTicks;

	public HighSpeedEscapeState(
			ResourceKey<Level> dimension,
			double baseDirX,
			double baseDirZ,
			double startX,
			double startZ,
			double targetDistance,
			int maxSafetyTicks,
			float initialYaw,
			int initialTurnSign
	) {
		this.dimension = dimension;
		this.baseDirX = baseDirX;
		this.baseDirZ = baseDirZ;
		this.targetDirX = baseDirX;
		this.targetDirZ = baseDirZ;
		this.moveDirX = baseDirX;
		this.moveDirZ = baseDirZ;
		this.startX = startX;
		this.startZ = startZ;
		this.checkpointX = startX;
		this.checkpointZ = startZ;
		this.targetDistance = targetDistance;
		this.maxSafetyTicks = maxSafetyTicks;
		this.smoothedYaw = initialYaw;
		this.preferredTurnSign = initialTurnSign;
	}
}
