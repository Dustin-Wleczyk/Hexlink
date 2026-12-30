package jempasam.hexlink.spirit

import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.Identifier
import net.minecraft.world.item.Item
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Items

data class SpiritKey(val family: Family, val value: Identifier) {
    enum class Family(val id: Identifier) {
        ENTITY(Identifier.parse("hexlink:entity")),
        ITEM(Identifier.parse("hexlink:item")),
        COLOR(Identifier.parse("hexlink:color")),
        BLOCK(Identifier.parse("hexlink:block")),
        POTION(Identifier.parse("hexlink:potion")),
        ENCHANTMENT(Identifier.parse("hexlink:enchantment")),
        BIOME(Identifier.parse("hexlink:biome")),
        SPECIAL(Identifier.parse("hexlink:special"));

        companion object {
            private fun fromId(id: Identifier) = entries.firstOrNull { it.id == id }
            val CODEC = Identifier.CODEC.comapFlatMap(
                { id -> fromId(id)?.let(DataResult<Family>::success) ?: DataResult.error { "Unsupported spirit type $id" } },
                Family::id,
            )
            val STREAM = Identifier.STREAM_CODEC.map({ id -> requireNotNull(fromId(id)) { "Unsupported spirit type $id" } }, Family::id)
        }
    }

    fun name(): Component = when (family) {
        Family.ENTITY -> Component.translatable(value.toLanguageKey("entity"))
        Family.ITEM -> item()?.defaultInstance?.hoverName ?: Component.literal(value.toString())
        Family.COLOR -> Component.literal(rgb()?.let(ColorSpirit::name) ?: value.toString())
        Family.BLOCK -> BuiltInRegistries.BLOCK.getOptional(value).map { it.name }.orElseGet { Component.literal(value.toString()) }
        Family.POTION -> BuiltInRegistries.MOB_EFFECT.getOptional(value).map { it.displayName }.orElseGet { Component.literal(value.toString()) }
        Family.ENCHANTMENT -> Component.translatable(value.toLanguageKey("enchantment"))
        Family.BIOME -> Component.translatable(value.toLanguageKey("biome"))
        Family.SPECIAL -> SpecialSpirit.find(value)?.name ?: Component.literal(value.toString())
    }

    fun item(): Item? = when (family) {
        Family.ITEM -> BuiltInRegistries.ITEM.getOptional(value).orElse(null)
        Family.BLOCK -> BuiltInRegistries.BLOCK.getOptional(value).orElse(null)?.asItem()
        else -> null
    }?.takeUnless { it == Items.AIR }

    fun rgb(): Int? =
        value.path.removePrefix("rgb/").toIntOrNull()?.takeIf {
            family == Family.COLOR && value.namespace == "hexlink" && value.path.startsWith("rgb/") && it in 0..0xffffff
        }

    companion object {
        private fun colorId(rgb: Int) = Identifier.fromNamespaceAndPath("hexlink", "rgb/$rgb")
        @JvmStatic fun color(rgb: Int) = SpiritKey(Family.COLOR, colorId(rgb))

        internal fun fromEncoded(family: Family, value: Identifier): SpiritKey {
            if (family == Family.COLOR && value.namespace == "minecraft") {
                value.path.toIntOrNull()?.takeIf { it in 0..0xffffff }?.let { return color(it) }
            }
            return SpiritKey(family, value)
        }

        internal val VALUE_CODEC: Codec<Identifier> =
            Codec.withAlternative(Identifier.CODEC, Codec.intRange(0, 0xffffff), ::colorId)

        fun ofItem(item: Item): SpiritKey = if (item is BlockItem)
            SpiritKey(Family.BLOCK, BuiltInRegistries.BLOCK.getKey(item.block))
        else SpiritKey(Family.ITEM, BuiltInRegistries.ITEM.getKey(item))

        @JvmStatic fun entity(id: Identifier) = SpiritKey(Family.ENTITY, id)
        val MAP = RecordCodecBuilder.mapCodec<SpiritKey> { inst ->
            inst.group(
                Family.CODEC.fieldOf("type").forGetter(SpiritKey::family),
                VALUE_CODEC.fieldOf("value").forGetter(SpiritKey::value),
            ).apply(inst, ::fromEncoded)
        }
        val CODEC = MAP.codec()
        val STORAGE_CODEC = Codec.withAlternative(CODEC, Identifier.CODEC, ::entity)
        val STREAM = StreamCodec.composite(Family.STREAM, SpiritKey::family, Identifier.STREAM_CODEC, SpiritKey::value, ::SpiritKey)
    }
}
