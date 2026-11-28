package jempasam.hexlink.spirit

import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.forge.casting.SpellPermissions
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.mojang.logging.LogUtils
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.RandomSource
import net.minecraft.world.attribute.EnvironmentAttributes
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.MobCategory
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.WorldGenLevel
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.ChunkGenerator
import net.minecraft.world.level.levelgen.placement.BiomeFilter
import net.minecraft.world.level.levelgen.placement.PlacedFeature
import net.minecraft.world.level.levelgen.placement.PlacementContext
import java.util.Optional

internal object BiomeSpirit {
    private const val PLACEMENT_DISTANCE_SQUARED = 400.0
    private const val FEATURE_ATTEMPTS = 5
    private val logger = LogUtils.getLogger()

    fun at(level: ServerLevel, pos: BlockPos): SpiritKey? = level.getBiome(pos).unwrapKey().orElse(null)
        ?.let { SpiritKey(SpiritKey.Family.BIOME, it.identifier()) }

    fun resolve(level: ServerLevel, key: SpiritKey): Biome? =
        level.registryAccess().lookupOrThrow(Registries.BIOME)
            .get(ResourceKey.create(Registries.BIOME, key.value)).orElse(null)?.value()

    fun canManifest(env: CastingEnvironment, origin: BlockPos): Boolean =
        env.world.hasChunkAt(origin) && env.canEditBlockAt(origin) && env.canEditBlockAt(origin.above()) &&
            env.world.getBlockState(origin.above()).isAir

    fun manifest(biome: Biome, env: CastingEnvironment, position: BlockPos, count: Int) {
        val world = env.world
        val level = CastingWorldGenLevel(world, env)
        val random = world.random
        val generator = world.chunkSource.generator
        for (group in biome.generationSettings.features()) {
            if (group.size() == 0) continue
            repeat(count) {
                val radius = count - 1
                val start = position.offset(random.nextIntBetweenInclusive(-radius, radius + 1), 0,
                    random.nextIntBetweenInclusive(-radius, radius + 1))
                val selection = random.nextInt(group.size())
                for (attempt in 0 until FEATURE_ATTEMPTS) {
                    val feature = group[(selection + attempt) % group.size()]
                    try {
                        if (placeFeature(level, generator, start, feature.value(), random)) break
                    } catch (exception: RuntimeException) {
                        logger.warn("Could not manifest biome feature {} at {}", feature, start, exception)
                        break
                    }
                }
            }
        }

        val above = position.above()
        val spawnAttribute = EnvironmentAttributes.NATURAL_MOB_SPAWNS
        val creatures = biome.modifiedEnvironmentAttributes.applyModifier(spawnAttribute, spawnAttribute.defaultValue())
            .getMobsToSpawn(MobCategory.CREATURE).unwrap()
        if (creatures.isNotEmpty()) {
            repeat(count) {
                val type = creatures[random.nextInt(creatures.size)].value().type()
                if (level.ensureCanWrite(above)) type.spawn(world, above, EntitySpawnReason.SPAWNER)
            }
        }
        if (biome.shouldSnow(level, above)) level.setBlock(above, Blocks.SNOW.defaultBlockState(), Block.UPDATE_ALL)
        if (biome.shouldFreeze(level, above)) level.setBlock(above, Blocks.ICE.defaultBlockState(), Block.UPDATE_ALL)
    }

    private fun placeFeature(level: CastingWorldGenLevel, generator: ChunkGenerator, origin: BlockPos,
                             placed: PlacedFeature, random: RandomSource): Boolean {
        if (!level.ensureCanWrite(origin)) return false
        val context = PlacementContext(level, generator, Optional.of(placed))
        var candidates = listOf(origin)
        for (modifier in placed.placement()) {
            if (modifier is BiomeFilter) continue
            val next = mutableListOf<BlockPos>()
            for (candidate in candidates) modifier.modify(context, random, candidate) { next.add(it.immutable()) }
            if (next.isEmpty()) return false
            candidates = next
        }
        val middle = BlockPos(
            candidates.minOf { it.x } + (candidates.maxOf { it.x } - candidates.minOf { it.x }) / 2,
            candidates.minOf { it.y } + (candidates.maxOf { it.y } - candidates.minOf { it.y }) / 2,
            candidates.minOf { it.z } + (candidates.maxOf { it.z } - candidates.minOf { it.z }) / 2
        )
        val offset = origin.subtract(middle)
        var successes = 0
        for (candidate in candidates) {
            if (candidate.distSqr(origin) >= PLACEMENT_DISTANCE_SQUARED) continue
            val target = candidate.offset(offset)
            if (level.ensureCanWrite(target) && placed.feature().value().place(level, generator, random, target)) successes++
        }
        return successes > 1
    }

    private class CastingWorldGenLevel(private val world: ServerLevel, private val env: CastingEnvironment) : WorldGenLevel by world {
        private val player = env.castingEntity as? ServerPlayer

        override fun ensureCanWrite(pos: BlockPos): Boolean = world.hasChunkAt(pos) && env.canEditBlockAt(pos)

        override fun setBlock(pos: BlockPos, state: BlockState, flags: Int): Boolean =
            setBlock(pos, state, flags, Block.UPDATE_LIMIT)

        override fun setBlockAndUpdate(pos: BlockPos, state: BlockState): Boolean =
            setBlock(pos, state, Block.UPDATE_ALL)

        override fun setBlock(pos: BlockPos, state: BlockState, flags: Int, remaining: Int): Boolean {
            if (!ensureCanWrite(pos)) return false
            val previous = world.getBlockState(pos)
            if (previous == state) return false
            if (!previous.isAir && previous.block != state.block &&
                !SpellPermissions.isBreakingAllowed(world, pos, previous, player)) return false
            if (!state.isAir && !SpellPermissions.isPlacingAllowed(world, pos, ItemStack(state.block), player)) return false
            return world.setBlock(pos, state, flags, remaining)
        }

        override fun removeBlock(pos: BlockPos, moving: Boolean): Boolean =
            canRemove(pos) && world.removeBlock(pos, moving)

        override fun destroyBlock(pos: BlockPos, drop: Boolean): Boolean = destroyBlock(pos, drop, null)

        override fun destroyBlock(pos: BlockPos, drop: Boolean, entity: Entity?): Boolean =
            destroyBlock(pos, drop, entity, Block.UPDATE_LIMIT)

        override fun destroyBlock(pos: BlockPos, drop: Boolean, entity: Entity?, remaining: Int): Boolean =
            canRemove(pos) && world.destroyBlock(pos, drop, entity, remaining)

        private fun canRemove(pos: BlockPos): Boolean =
            ensureCanWrite(pos) && SpellPermissions.isBreakingAllowed(world, pos, world.getBlockState(pos), player)

        override fun addFreshEntity(entity: Entity): Boolean =
            ensureCanWrite(entity.blockPosition()) && world.addFreshEntity(entity)

        override fun addFreshEntityWithPassengers(entity: Entity) {
            if (entity.selfAndPassengers.allMatch { ensureCanWrite(it.blockPosition()) })
                world.addFreshEntityWithPassengers(entity)
        }
    }

    data class ExtractionRule(val items: Set<Identifier>, val invert: Boolean) {
        fun accepts(stack: ItemStack): Boolean = !stack.isEmpty && stack.item !is BlockItem &&
            (BuiltInRegistries.ITEM.getKey(stack.item) in items) != invert
    }

    fun parseExtraction(nodes: JsonArray): ExtractionRule? {
        if (nodes.size() != 3 || nodes[1] != JsonPrimitive("hexlink:item") || nodes[2] != JsonPrimitive("hexlink:biome"))
            return null
        val predicate = nodes[0] as? JsonObject ?: return null
        if (predicate.get("node") != JsonPrimitive("hexlink:item_predicate")) return null
        val items = predicate.get("items") as? JsonArray ?: return null
        val ids = items.map { raw ->
            if (raw !is JsonPrimitive || !raw.isString) return null
            Identifier.tryParse(raw.asString) ?: return null
        }
        val invert = (predicate.get("not") as? JsonPrimitive)?.takeIf { it.isBoolean }?.asBoolean ?: false
        return ExtractionRule(ids.toSet(), invert)
    }
}
