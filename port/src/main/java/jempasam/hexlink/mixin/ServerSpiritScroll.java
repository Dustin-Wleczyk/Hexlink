package jempasam.hexlink.mixin;

import at.petrak.hexcasting.common.msgs.MsgShiftScrollC2S;
import jempasam.hexlink.item.ScrollableSpirits;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = MsgShiftScrollC2S.class, remap = false)
abstract class ServerSpiritScroll {
    @Inject(method = "handleForHand", at = @At("TAIL"))
    private void hexlink$scrollHeldSpirit(ServerPlayer sender, InteractionHand hand, double delta, CallbackInfo callback) {
        if (!Double.isFinite(delta) || delta == 0 || !sender.isAlive() || sender.isSpectator()) return;
        var stack = sender.getItemInHand(hand);
        if (stack.getItem() instanceof ScrollableSpirits scrollable) {
            scrollable.rotateSpirits(stack, delta > 0);
            sender.containerMenu.broadcastChanges();
        }
    }
}
