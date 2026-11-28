package jempasam.hexlink

import at.petrak.hexcasting.api.HexRegistries
import at.petrak.hexcasting.common.items.ItemStaff
import jempasam.hexlink.block.SpiritContainerBlock
import jempasam.hexlink.operators.spells.OpVortexSpirit
import jempasam.hexlink.operators.spells.OpFillSpell
import jempasam.hexlink.recipe.vortex.BurningVortexHandler
import jempasam.hexlink.recipe.vortex.CompostingVortexHandler
import jempasam.hexlink.recipe.vortex.ColorVortexHandler
import jempasam.hexlink.recipe.vortex.SmeltingVortexHandler
import jempasam.hexlink.recipe.vortex.PatternVortexHandler
import jempasam.hexlink.recipe.vortex.SimpleVortexHandler
import jempasam.hexlink.recipe.vortex.VortexViewerData
import jempasam.hexlink.item.SingleSpiritContainerItem
import jempasam.hexlink.item.MixedPigment
import jempasam.hexlink.item.ThemedCrystal
import jempasam.hexlink.recipe.MixedPigmentRecipe
import jempasam.hexlink.spirit.SpiritKey
import jempasam.hexlink.spirit.SpecialSpirit
import at.petrak.hexcasting.api.casting.ActionRegistryEntry
import at.petrak.hexcasting.api.casting.castables.Action
import at.petrak.hexcasting.api.casting.math.HexDir
import at.petrak.hexcasting.api.casting.math.HexPattern
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.Identifier
import net.minecraft.world.item.CreativeModeTab
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Rarity
import net.minecraft.world.item.crafting.RecipeSerializer
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.common.Mod
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.AddServerReloadListenersEvent
import net.neoforged.neoforge.registries.DeferredRegister

@Mod(Hexlink.MOD_ID)
class Hexlink(bus: IEventBus) {
    init {
        SpiritContainerBlock.register(bus)
        SimpleVortexHandler.register(bus)
        BurningVortexHandler.register(bus)
        CompostingVortexHandler.register(bus)
        ColorVortexHandler.register(bus)
        SmeltingVortexHandler.register(bus)
        PatternVortexHandler.register(bus)
        VortexViewerData.register(bus)
        items.register(bus)
        components.register(bus)
        iotas.register(bus)
        serializers.register(bus)
        actions.register(bus)
        tabs.register(bus)
        NeoForge.EVENT_BUS.addListener(LevelRanks::register)
        NeoForge.EVENT_BUS.addListener { event: AddServerReloadListenersEvent ->
            event.addListener(id("extractor_loader"), EntityExtractors())
            event.addListener(id("material_extractors"), MaterialExtractors())
            event.addListener(id("spirit_loader"), SpiritManifestationSettings())
            event.addListener(id("special_spirit_loader"), SpecialSpirit.Companion.Loader())
        }
    }

    companion object {
        const val MOD_ID = "hexlink"
        internal fun id(path: String) = Identifier.fromNamespaceAndPath(MOD_ID, path)
        internal val entityFamily = id("entity")

        private val items = DeferredRegister.createItems(MOD_ID)
        private val components = DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, MOD_ID)
        private val serializers = DeferredRegister.create(Registries.RECIPE_SERIALIZER, MOD_ID)
        private val iotas = DeferredRegister.create(HexRegistries.IOTA_TYPE, MOD_ID)
        private val actions = DeferredRegister.create(HexRegistries.ACTION, MOD_ID)
        private val tabs = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID)

        @JvmField val CRYSTAL = items.registerItem("crystal") { Crystal(it.rarity(Rarity.EPIC).stacksTo(1)) }
        @JvmField val PHILOSOPHICAL_CRYSTAL = items.registerItem("philosophical_crystal") {
            ThemedCrystal(it.stacksTo(1).rarity(Rarity.EPIC), haunted = false)
        }
        @JvmField val HAUNTED_CRYSTAL = items.registerItem("haunted_crystal") {
            ThemedCrystal(it.durability(100).rarity(Rarity.EPIC), haunted = true)
        }
        @JvmField val CRYSTAL_SPIRITS = components.register("crystal_spirits") { ->
            DataComponentType.builder<List<SpiritKey>>().persistent(SpiritKey.STORAGE_CODEC.sizeLimitedListOf(ThemedCrystal.MAX_SPIRITS))
                .networkSynchronized(SpiritKey.STREAM.apply(ByteBufCodecs.list(ThemedCrystal.MAX_SPIRITS))).build()
        }
        @JvmField val MIXED_PIGMENT = items.registerItem("mixed_pigment", ::MixedPigment)
        @JvmField val PIGMENT_COLORS = components.register("mixed_pigment_colors") { ->
            DataComponentType.builder<MixedPigment.Palette>().persistent(MixedPigment.Palette.CODEC)
                .networkSynchronized(MixedPigment.Palette.STREAM).build()
        }
        internal val mixedPigmentRecipe = serializers.register("mixed_pigment") { ->
            RecipeSerializer(MixedPigmentRecipe.CODEC, MixedPigmentRecipe.STREAM)
        }
        @JvmField val TABLET = items.registerItem("tablet") { SpiritBag(it.stacksTo(1), 1, 10) }
        @JvmField val SMALL_BAG = items.registerItem("small_bag") { SpiritBag(it.stacksTo(1), 2, 30) }
        @JvmField val MEDIUM_BAG = items.registerItem("medium_bag") { SpiritBag(it.stacksTo(1), 5, 100) }
        @JvmField val BIG_BAG = items.registerItem("big_bag") { SpiritBag(it.stacksTo(1), 10, 300) }

        @JvmField val VORTEX_ITEM = items.registerSimpleBlockItem(SpiritContainerBlock.VORTEX)
        @JvmField val BIG_TABLET = items.registerSimpleBlockItem(SpiritContainerBlock.BIG_TABLET)
        @JvmField val SPIRIT = items.registerItem("spirit", ::SingleSpiritContainerItem)
        private val staves = listOf("tablet_staff", "spirit_staff", "big_tablet_on_a_stick", "pure_media_staff").map { staff ->
            items.registerItem(staff) { ItemStaff(it.stacksTo(1)) }
        }
        @JvmField val SPIRIT_VALUE = components.register("spirit") { ->
            DataComponentType.builder<SpiritKey>().persistent(SpiritKey.STORAGE_CODEC)
                .networkSynchronized(SpiritKey.STREAM).build()
        }

        @JvmField val EXTRACTOR = components.register("extractor") { ->
            DataComponentType.builder<Identifier>().persistent(Identifier.CODEC)
                .networkSynchronized(Identifier.STREAM_CODEC).build()
        }
        internal val souls = components.register("souls") { ->
            DataComponentType.builder<List<SpiritCount>>().persistent(SpiritCount.CODEC.sizeLimitedListOf(10))
                .networkSynchronized(SpiritCount.STREAM.apply(ByteBufCodecs.list(10))).build()
        }
        internal val spirit = iotas.register("spirit") { -> SpiritIota.TYPE }

        init {
            tabs.register("main") { ->
                CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.hexlink.hexlink"))
                    .icon { ItemStack(CRYSTAL.get()) }
                    .displayItems { _, output ->
                        for (extractor in (EntityExtractors.available() + MaterialExtractors.available() + entityFamily).distinct()) {
                            val stack = ItemStack(CRYSTAL.get())
                            stack.set(EXTRACTOR.get(), extractor)
                            output.accept(stack)
                        }
                        output.accept(MIXED_PIGMENT.get())
                        for (crystal in listOf(PHILOSOPHICAL_CRYSTAL, HAUNTED_CRYSTAL)) {
                            val example = ItemStack(crystal.get())
                            example.set(CRYSTAL_SPIRITS.get(), listOf(SpiritKey.entity(Identifier.parse("minecraft:blaze"))))
                            output.accept(example)
                        }
                        output.accept(TABLET.get())
                        output.accept(SMALL_BAG.get())
                        output.accept(MEDIUM_BAG.get())
                        output.accept(BIG_BAG.get())
                        staves.forEach { output.accept(it.get()) }
                    }.build()
            }

            register("spirit_look", "aawddaweqqqqq", LookForSpirit)
            register("spirit_vortex", "aawddaweaqa", OpVortexSpirit)
            register("spirit_extraction", "aawddaweddwaa", ExtractSpirit)
            register("spirit_transfer", "aawddawdaqqqa", TransferSpirit)
            register("spirit_manifestation", "aawddaweqaeaq", ManifestSpirit(false))
            register("spirit_self_manifestation", "aawddaweqaeaqa", ManifestSpirit(true))
            register("spirit_transfer_look", "aawddaeqqqqq", ReadSpirit(false))
            register("spirit_transfer_look_all", "aawddaqeeeee", ReadAllSpirits)
            register("spirit_self_transfer_look", "aawddaeqqqqqaw", ReadSpirit(true))
            register("spirit_transfer_count", "aawddaeqq", CountSpirit(false))
            register("spirit_self_transfer_count", "aawddaeqqaw", CountSpirit(true))
            register("write_spell", "waaddaawwwddaaddwaweqqqqqwaeaeaeaeaeaqwwwewddaaddwwwaaddaaw", OpFillSpell)
        }

        private fun register(name: String, angles: String, action: Action) {
            actions.register(name) { -> ActionRegistryEntry(HexPattern.fromAngleString(angles, HexDir.NORTH_EAST), action) }
        }
    }
}

data class SpiritCount(val spirit: SpiritKey, val count: Int) {
    constructor(entityType: Identifier, count: Int) : this(SpiritKey.entity(entityType), count)
    val entityType: Identifier get() = spirit.value

    companion object {
        private val count = Codec.intRange(1, 300)
        private val current = RecordCodecBuilder.create<SpiritCount> { inst ->
            inst.group(
                SpiritKey.CODEC.fieldOf("spirit").forGetter(SpiritCount::spirit),
                count.fieldOf("count").forGetter(SpiritCount::count),
            ).apply(inst, ::SpiritCount)
        }
        private val legacy = RecordCodecBuilder.create<SpiritCount> { inst ->
            inst.group(
                Identifier.CODEC.fieldOf("entity").forGetter(SpiritCount::entityType),
                count.fieldOf("count").forGetter(SpiritCount::count),
            ).apply(inst) { id, amount -> SpiritCount(id, amount) }
        }
        val CODEC = Codec.withAlternative(current, legacy)
        val STREAM = StreamCodec.composite(
            SpiritKey.STREAM, SpiritCount::spirit,
            ByteBufCodecs.VAR_INT.map({ count -> require(count in 1..300); count }, { it }), SpiritCount::count, ::SpiritCount
        )
    }
}

class Crystal(properties: Properties) : Item(properties) {
    override fun getName(stack: ItemStack): Component {
        val type = stack.get(Hexlink.EXTRACTOR.get())
        val name = type?.let { EntityExtractors.get(it)?.name ?: MaterialExtractors.get(it)?.name }
        return if (name == null) Component.translatable("item.hexlink.crystal.none")
        else Component.translatable("item.hexlink.crystal", name)
    }
}
