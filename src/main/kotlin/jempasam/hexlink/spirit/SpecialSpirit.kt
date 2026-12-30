package jempasam.hexlink.spirit

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentSerialization
import net.minecraft.resources.FileToIdConverter
import net.minecraft.resources.Identifier
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener
import net.minecraft.util.profiling.ProfilerFiller
import java.util.Optional

class SpecialSpirit(
    private val all: Optional<SpiritKey>,
    private val at: Optional<SpiritKey>,
    private val inside: Optional<SpiritKey>,
    val name: Component,
    val color: Int,
    private val lookBoth: Optional<SpiritKey>,
    private val lookAt: Optional<SpiritKey>,
    private val lookInside: Optional<SpiritKey>,
) {
    constructor(all: Optional<SpiritKey>, at: Optional<SpiritKey>, inside: Optional<SpiritKey>, name: Component, color: Int) :
        this(all, at, inside, name, color, Optional.empty(), Optional.empty(), Optional.empty())

    fun manifestation(targetsEntity: Boolean) = (if (targetsEntity) inside else at).orElseGet { all.orElse(null) }

    fun look(targetsEntity: Boolean): SpiritKey? {
        val explicit = if (targetsEntity) lookInside else lookAt
        val shared = if (targetsEntity) inside else at
        return explicit.orElseGet { shared.orElseGet { lookBoth.orElseGet { all.orElse(null) } } }
    }

    companion object {
        private val CODEC = RecordCodecBuilder.create<SpecialSpirit> { inst ->
            inst.group(
                SpiritKey.CODEC.optionalFieldOf("all").forGetter { it.all },
                SpiritKey.CODEC.optionalFieldOf("at").forGetter { it.at },
                SpiritKey.CODEC.optionalFieldOf("in").forGetter { it.inside },
                ComponentSerialization.CODEC.fieldOf("name").forGetter(SpecialSpirit::name),
                Codec.INT.fieldOf("color").forGetter(SpecialSpirit::color),
                SpiritKey.CODEC.optionalFieldOf("look").forGetter { it.lookBoth },
                SpiritKey.CODEC.optionalFieldOf("lookAt").forGetter { it.lookAt },
                SpiritKey.CODEC.optionalFieldOf("lookIn").forGetter { it.lookInside },
            ).apply(inst, ::SpecialSpirit)
        }
        @Volatile private var entries = emptyMap<Identifier, SpecialSpirit>()

        fun find(id: Identifier) = entries[id]

        internal class Loader : SimpleJsonResourceReloadListener<SpecialSpirit>(CODEC, FileToIdConverter.json("special_spirits")) {
            override fun apply(data: Map<Identifier, SpecialSpirit>, manager: ResourceManager, profiler: ProfilerFiller) {
                entries = data.toMap()
            }
        }
    }
}
