package jempasam.hexlink.item

import at.petrak.hexcasting.api.item.PigmentItem
import at.petrak.hexcasting.api.pigment.ColorProvider
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import jempasam.hexlink.Hexlink
import net.minecraft.core.component.DataComponents
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.PI
import kotlin.math.sin

class MixedPigment(properties: Properties) : Item(properties), PigmentItem {
    override fun provideColor(stack: ItemStack, owner: UUID): ColorProvider {
        val palette = colors(stack)
        return object : ColorProvider() {
            override fun getRawColor(time: Float, position: Vec3): Int {
                val blend = sin((time.toDouble() % 2) * PI / 2).coerceIn(0.0, 1.0)
                return 0xff000000.toInt() or palette.interpolate(blend)
            }
        }
    }

    data class Palette(val first: Int, val second: Int) {
        internal fun interpolate(blend: Double): Int {
            var rgb = 0
            for (shift in CHANNELS) {
                val firstChannel = (first shr shift) and 255
                val secondChannel = (second shr shift) and 255
                val channel = (firstChannel * blend + secondChannel * (1.0 - blend)).toInt()
                rgb = rgb or (channel shl shift)
            }
            return rgb
        }

        companion object {
            private const val MAX_RGB = 0xffffff
            private val CHANNELS = intArrayOf(16, 8, 0)
            private val rgb = Codec.intRange(0, MAX_RGB)
            val WHITE = Palette(MAX_RGB, MAX_RGB)
            val CODEC = RecordCodecBuilder.create<Palette> { instance ->
                instance.group(rgb.fieldOf("first").forGetter(Palette::first),
                    rgb.fieldOf("second").forGetter(Palette::second)).apply(instance, ::Palette)
            }
            val STREAM: StreamCodec<RegistryFriendlyByteBuf, Palette> = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Palette::first, ByteBufCodecs.VAR_INT, Palette::second, ::Palette,
            )
        }
    }

    companion object {
        @JvmStatic
        fun colors(stack: ItemStack): Palette {
            stack.get(Hexlink.PIGMENT_COLORS.get())?.let { return it }
            val legacy = stack.get(DataComponents.CUSTOM_DATA)?.copyTag() ?: return Palette.WHITE
            fun oldColor(key: String, fallback: Int): Int = legacy.getInt(key).orElseGet {
                legacy.getStringOr(key, "").toIntOrNull() ?: fallback
            }.coerceIn(0, 0xffffff)
            return Palette(oldColor("color1", Palette.WHITE.first), oldColor("color2", Palette.WHITE.second))
        }
    }
}
