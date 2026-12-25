package com.villagertroll.prank;

import net.minecraft.world.item.trading.Merchant;

/**
 * Accessor interface mixed into {@link net.minecraft.world.inventory.MerchantMenu}
 * to retrieve the backing {@link Merchant} safely on the server.
 */
public interface MerchantMenuAccess {
	Merchant villagerTroll$getTrader();
}
