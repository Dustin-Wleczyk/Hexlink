package jempasam.hexlink.client

import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import jempasam.hexlink.Hexlink
import jempasam.hexlink.item.MixedPigment
import net.minecraft.client.color.item.ItemTintSource
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent

data class MixedPigmentTint(private val layer: Int) : ItemTintSource {
    override fun calculate(stack: ItemStack, level: ClientLevel?, owner: LivingEntity?): Int {
        val colors = MixedPigment.colors(stack)
        return 0xff000000.toInt() or if (layer == 0) colors.first else colors.second
    }

    override fun type(): MapCodec<MixedPigmentTint> = CODEC

    companion object {
        val CODEC: MapCodec<MixedPigmentTint> =
            Codec.intRange(0, 1).fieldOf("layer").xmap(::MixedPigmentTint, MixedPigmentTint::layer)
    }
}

@EventBusSubscriber(modid = Hexlink.MOD_ID, value = [Dist.CLIENT])
object HexlinkItemTints {
    @JvmStatic
    @SubscribeEvent
    fun register(event: RegisterColorHandlersEvent.ItemTintSources) {
        event.register(Identifier.fromNamespaceAndPath(Hexlink.MOD_ID, "mixed_pigment"), MixedPigmentTint.CODEC)
    }
}
