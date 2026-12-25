package com.villagertroll.client.mixin;

import com.villagertroll.VillagerTrollState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Renders original villager trade costs crossed out down to 0 and keeps arrows unlocked
 * strictly when the currently open merchant session is eligible for free trading.
 */
@Mixin(targets = "net.minecraft.client.gui.screens.inventory.MerchantScreen$TradeOfferButton")
public abstract class TradeOfferButtonMixin {
	@Unique
	private static final Identifier VILLAGER_TROLL_STRIKETHROUGH_SPRITE =
			Identifier.withDefaultNamespace("container/villager/discount_strikethrough");

	@Unique
	private static final Identifier VILLAGER_TROLL_TRADE_ARROW_SPRITE =
			Identifier.withDefaultNamespace("container/villager/trade_arrow");

	@Shadow
	@Final
	private MerchantOffer offer;

	@Inject(method = "extractAndDecorateCostA", at = @At("HEAD"), cancellable = true)
	private void villagerTroll$renderZeroCostA(
			GuiGraphicsExtractor graphics,
			ItemStack costA,
			ItemStack baseCostA,
			int x,
			int y,
			CallbackInfo ci
	) {
		if (!VillagerTrollState.isClientSessionFree()) {
			return;
		}

		Font font = Minecraft.getInstance().font;
		graphics.fakeItem(baseCostA, x, y);
		graphics.itemDecorations(font, baseCostA, x, y, baseCostA.getCount() == 1 ? "1" : null);
		graphics.itemDecorations(font, costA, x + 14, y, "0");
		graphics.blitSprite(GuiPipeline.TEXTURED, VILLAGER_TROLL_STRIKETHROUGH_SPRITE, x + 7, y + 12, 9, 2);
		ci.cancel();
	}

	@Inject(
			method = "extractContents(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/gui/screens/inventory/MerchantScreen$TradeOfferButton;extractButtonArrows(Lnet/minecraft/client/gui/GuiGraphicsExtractor;I)V"
			)
	)
	private void villagerTroll$strikeOutCostB(GuiGraphicsExtractor graphics, CallbackInfo ci) {
		if (!VillagerTrollState.isClientSessionFree()) {
			return;
		}

		ItemStack costB = this.offer.getCostB();
		if (!costB.isEmpty()) {
			AbstractWidget self = (AbstractWidget) (Object) this;
			int x = self.getX() + 35;
			int y = self.getY() + 1;
			graphics.blitSprite(GuiPipeline.TEXTURED, VILLAGER_TROLL_STRIKETHROUGH_SPRITE, x + 7, y + 12, 9, 2);
		}
	}

	@Inject(method = "extractButtonArrows", at = @At("HEAD"), cancellable = true)
	private void villagerTroll$renderUnlockedArrow(GuiGraphicsExtractor graphics, int y, CallbackInfo ci) {
		if (!VillagerTrollState.isClientSessionFree()) {
			return;
		}

		AbstractWidget self = (AbstractWidget) (Object) this;
		graphics.blitSprite(
				GuiPipeline.TEXTURED,
				VILLAGER_TROLL_TRADE_ARROW_SPRITE,
				self.getX() + 35 + 20,
				y + 3,
				10,
				9
		);
		ci.cancel();
	}
}
