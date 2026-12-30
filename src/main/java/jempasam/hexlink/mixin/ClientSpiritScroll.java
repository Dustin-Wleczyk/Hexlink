package jempasam.hexlink.mixin;

import at.petrak.hexcasting.client.ShiftScrollListener;
import jempasam.hexlink.item.ScrollableSpirits;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ShiftScrollListener.class, remap = false)
abstract class ClientSpiritScroll {
    @Inject(method = "IsScrollableItem", at = @At("RETURN"), cancellable = true)
    private static void hexlink$allowSpiritScroll(Item item, CallbackInfoReturnable<Boolean> result) {
        if (item instanceof ScrollableSpirits) result.setReturnValue(true);
    }
}
