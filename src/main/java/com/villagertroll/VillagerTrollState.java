package com.villagertroll;

/**
 * Holds the master toggle state ({@code /trolltrade on|off}, default ON) and the
 * active client-side merchant session's free-trade eligibility synced from the server.
 */
public final class VillagerTrollState {
	private static volatile boolean enabled = true;
	private static volatile int clientSessionContainerId = -1;
	private static volatile boolean clientSessionFree = false;

	private VillagerTrollState() {
	}

	public static boolean isEnabled() {
		return enabled;
	}

	public static void setEnabled(boolean value) {
		enabled = value;
		if (!value) {
			clientSessionFree = false;
		}
	}

	public static void setClientSession(int containerId, boolean free) {
		clientSessionContainerId = containerId;
		clientSessionFree = free;
	}

	public static boolean isClientSessionFree() {
		return enabled && clientSessionFree;
	}

	public static boolean isClientSessionFree(int containerId) {
		return enabled && clientSessionFree && clientSessionContainerId == containerId;
	}

	public static void clearClientSession(int containerId) {
		if (clientSessionContainerId == containerId) {
			clientSessionContainerId = -1;
			clientSessionFree = false;
		}
	}

	public static void clearClientSession() {
		clientSessionContainerId = -1;
		clientSessionFree = false;
	}

	public static void resetToDefault() {
		enabled = true;
		clearClientSession();
	}
}
