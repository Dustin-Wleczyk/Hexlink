package jempasam.hexlink

import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.IotaType
import com.google.gson.JsonObject
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonPrimitive
import jempasam.hexlink.spirit.ItemSpirit
import jempasam.hexlink.spirit.BiomeSpirit
import jempasam.hexlink.spirit.SpiritKey
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import com.mojang.serialization.Dynamic
import com.mojang.serialization.JsonOps
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.FileToIdConverter
import net.minecraft.resources.Identifier
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener
import net.minecraft.tags.TagKey
import net.minecraft.util.profiling.ProfilerFiller
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity

internal data class EntityExtractor(val name: String, val cost: Int, val filters: List<Pair<TagKey<EntityType<*>>, Boolean>>) {
    fun accepts(entity: Entity): Boolean =
        !entity.isRemoved && entity.type.canSummon() && entity.type.canSerialize() &&
            (entity !is LivingEntity || entity.health <= 4.0f) &&
            filters.all { (tag, invert) -> entity.type.builtInRegistryHolder().`is`(tag) != invert }
}

internal class EntityExtractors : SimpleJsonResourceReloadListener<Dynamic<*>>(Codec.PASSTHROUGH, FileToIdConverter.json("extractors")) {
    override fun apply(data: Map<Identifier, Dynamic<*>>, manager: ResourceManager, profiler: ProfilerFiller) {
        loaded = data.mapNotNull { (id, raw) ->
            val definition = raw.convert(JsonOps.INSTANCE).value as? JsonObject ?: return@mapNotNull null
            val nodes = definition.get("nodes") as? com.google.gson.JsonArray ?: return@mapNotNull null
            if (nodes.isEmpty || nodes.last() != JsonPrimitive("hexlink:entity")) return@mapNotNull null
            val filters = nodes.toList().dropLast(1).map { node ->
                val predicate = node as? JsonObject ?: return@mapNotNull null
                if (predicate.get("node")?.asString != "hexlink:entity_predicate") return@mapNotNull null
                val tag = predicate.get("type")?.asString?.takeIf { it.startsWith('#') }
                    ?.substring(1)?.let(Identifier::tryParse) ?: return@mapNotNull null
                TagKey.create(Registries.ENTITY_TYPE, tag) to (predicate.get("not")?.asBoolean ?: false)
            }
            id to EntityExtractor(definition.get("name")?.asString ?: id.path,
                definition.get("media_cost")?.asInt?.coerceAtLeast(0) ?: 2, filters)
        }.toMap()
    }

    companion object {
        @Volatile private var loaded = emptyMap<Identifier, EntityExtractor>()
        fun get(id: Identifier) = loaded[id]
        fun available() = loaded.keys.sorted()
    }
}

internal sealed interface ExtractorChoice {
    data class Family(val type: SpiritKey.Family, val itemRule: ItemSpirit.ExtractionRule? = null) : ExtractorChoice
    data class Reference(val id: Identifier) : ExtractorChoice
    data class BiomeMaterial(val rule: BiomeSpirit.ExtractionRule) : ExtractorChoice
}

internal data class MaterialExtractor(val name: String, val cost: Int, val choices: List<ExtractorChoice>)

internal class MaterialExtractors : SimpleJsonResourceReloadListener<Dynamic<*>>(
    Codec.PASSTHROUGH, FileToIdConverter.json("extractors"),
) {
    override fun apply(data: Map<Identifier, Dynamic<*>>, manager: ResourceManager, profiler: ProfilerFiller) {
        loaded = data.mapNotNull { (id, raw) ->
            val definition = raw.convert(JsonOps.INSTANCE).value as? JsonObject ?: return@mapNotNull null
            val node = definition.get("nodes")
            val choices = if (node is JsonArray && node.firstOrNull() == JsonPrimitive("ANY")) {
                node.drop(1).map { choice(it) ?: return@mapNotNull null }
            } else listOf(choice(node) ?: return@mapNotNull null)
            if (choices.isEmpty()) return@mapNotNull null
            id to MaterialExtractor(definition.get("name")?.asString ?: id.path,
                definition.get("media_cost")?.asInt?.coerceAtLeast(0) ?: 2, choices)
        }.toMap()
    }

    private fun choice(node: JsonElement?): ExtractorChoice? = when (node) {
        JsonPrimitive("hexlink:item") -> ExtractorChoice.Family(SpiritKey.Family.ITEM, ItemSpirit.ExtractionRule(null))
        JsonPrimitive("hexlink:block") -> ExtractorChoice.Family(SpiritKey.Family.BLOCK)
        JsonPrimitive("hexlink:potion") -> ExtractorChoice.Family(SpiritKey.Family.POTION)
        JsonPrimitive("hexlink:enchantment") -> ExtractorChoice.Family(SpiritKey.Family.ENCHANTMENT)
        JsonPrimitive("hexlink:biome") -> ExtractorChoice.Family(SpiritKey.Family.BIOME)
        JsonPrimitive("hexlink:entity") -> ExtractorChoice.Reference(Hexlink.entityFamily)
        is JsonArray -> BiomeSpirit.parseExtraction(node)?.let { ExtractorChoice.BiomeMaterial(it) }
            ?: ItemSpirit.parseExtraction(node)?.let { ExtractorChoice.Family(SpiritKey.Family.ITEM, it) }
        is JsonObject -> if (node.get("node") == JsonPrimitive("hexlink:reference")) {
            (node.get("id") as? JsonPrimitive)?.asString?.let(Identifier::tryParse)?.let { ExtractorChoice.Reference(it) }
        } else null
        else -> null
    }

    companion object {
        @Volatile private var loaded = emptyMap<Identifier, MaterialExtractor>()
        fun get(id: Identifier) = loaded[id]
        fun available() = loaded.keys.sorted()
    }
}

internal class SpiritManifestationSettings : SimpleJsonResourceReloadListener<Int>(Codec.intRange(0, Int.MAX_VALUE)
    .optionalFieldOf("media_cost", 5).codec(), FileToIdConverter.json("hexlink_spirits")) {
    override fun apply(data: Map<Identifier, Int>, manager: ResourceManager, profiler: ProfilerFiller) {
        costs = data.toMap()
    }

    companion object {
        @Volatile private var costs = emptyMap<Identifier, Int>()
        fun mediaCost(family: SpiritKey.Family): Int = costs[family.id] ?: 5
    }
}

open class SpiritIota(val spiritKey: SpiritKey) : Iota({ Hexlink.spirit.get() }) {
    override fun isTruthy(env: CastingEnvironment?) = true
    override fun toleratesOther(that: Iota?) = that is SpiritIota && spiritKey == that.spiritKey
    override fun hashCode() = spiritKey.hashCode()
    override fun display(): Component = spiritKey.name().copy().append(Component.translatable("hexlink.spirit"))

    companion object {
        private val codec = RecordCodecBuilder.mapCodec<SpiritIota> { inst ->
            inst.group(
                SpiritKey.Family.CODEC.fieldOf("spirit_type").forGetter { it.spiritKey.family },
                SpiritKey.VALUE_CODEC.fieldOf("value").forGetter { it.spiritKey.value },
            ).apply(inst) { family, id -> of(SpiritKey.fromEncoded(family, id)) }
        }
        @JvmStatic
        fun of(key: SpiritKey) = if (key.family == SpiritKey.Family.ENTITY) EntitySpiritIota(key.value) else SpiritIota(key)

        val TYPE = object : IotaType<SpiritIota>() {
            override fun codec() = codec
            override fun streamCodec(): StreamCodec<RegistryFriendlyByteBuf, SpiritIota> =
                SpiritKey.STREAM.map(::of, SpiritIota::spiritKey).cast()
            override fun color() = 0xcde7ff
        }
    }
}

class EntitySpiritIota(val entityType: Identifier) : SpiritIota(SpiritKey.entity(entityType)) {
    companion object {
        val TYPE get() = SpiritIota.TYPE
        internal fun from(type: EntityType<*>) = EntitySpiritIota(BuiltInRegistries.ENTITY_TYPE.getKey(type))
    }
}
