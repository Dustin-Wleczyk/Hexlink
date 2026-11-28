package jempasam.hexlink

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.asActionResult
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.ConstMediaAction
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getEntity
import at.petrak.hexcasting.api.casting.getIntBetween
import at.petrak.hexcasting.api.casting.iota.DoubleIota
import at.petrak.hexcasting.api.casting.iota.EntityIota
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.ListIota
import at.petrak.hexcasting.api.casting.iota.NullIota
import at.petrak.hexcasting.api.casting.iota.Vec3Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapEntityNotFound
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import jempasam.hexlink.spirit.BlockSpirit
import jempasam.hexlink.spirit.BiomeSpirit
import jempasam.hexlink.spirit.EnchantmentSpirit
import jempasam.hexlink.spirit.ItemSpirit
import jempasam.hexlink.spirit.PotionSpirit
import jempasam.hexlink.spirit.SpecialSpirit
import jempasam.hexlink.spirit.SpiritKey
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.tags.ItemTags
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Items
import net.minecraft.world.item.alchemy.PotionContents
import java.util.Optional
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.entity.EntitySpawnReason

private fun invalid(datum: Iota, index: Int, requirement: String) =
    MishapInvalidIota(datum, index, Component.translatable("hexlink.mishap.$requirement"))

private fun Iota.spirit(index: Int) = (this as? SpiritIota)?.spiritKey ?: throw invalid(this, index, "spirit")
private fun render(action: (CastingEnvironment) -> Unit) = object : RenderedSpell {
    override fun cast(env: CastingEnvironment) = action(env)
}

internal object LookForSpirit : ConstMediaAction {
    override val argc = 2

    override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
        val spirit = (args[0] as? SpiritIota)?.spiritKey
            ?: throw MishapInvalidIota(args[0], 1, Component.translatable("hexlink.spirit_iota"))
        val target = args[1]
        return when (target) {
            is Vec3Iota -> {
                val point = target.vec3
                env.assertVecInRange(point)
                val type = lookup(spirit, false) ?: return false.asActionResult
                val area = AABB.ofSize(point, .7, .7, .7)
                when (type.family) {
                    SpiritKey.Family.ENTITY -> env.world.getEntities(null, area) {
                        BuiltInRegistries.ENTITY_TYPE.getKey(it.type) == type.value
                    }.isNotEmpty()
                    SpiritKey.Family.BLOCK -> BuiltInRegistries.BLOCK.getKey(env.world.getBlockState(BlockPos.containing(point)).block) == type.value
                    SpiritKey.Family.ITEM -> env.world.getEntitiesOfClass(ItemEntity::class.java, area) {
                        BuiltInRegistries.ITEM.getKey(it.item.item) == type.value
                    }.isNotEmpty()
                    SpiritKey.Family.COLOR -> matchesColor(type, target, env)
                    SpiritKey.Family.ENCHANTMENT -> itemSpots(target, env, false).firstOrNull()
                        ?.let { EnchantmentSpirit.find(it.stack, type.value) } == true
                    SpiritKey.Family.BIOME -> BiomeSpirit.at(env.world, BlockPos.containing(point)) == type
                    else -> false
                }
            }
            is EntityIota -> {
                val entity = args.getEntity(env.world, 1, argc)
                env.assertEntityInRange(entity)
                val type = lookup(spirit, true) ?: return false.asActionResult
                when (type.family) {
                    SpiritKey.Family.ENTITY -> BuiltInRegistries.ENTITY_TYPE.getKey(entity.type) == type.value
                    SpiritKey.Family.BLOCK -> {
                        val block = (itemSpots(target, env, false).firstOrNull()?.stack?.item as? BlockItem)?.block
                        block != null && BuiltInRegistries.BLOCK.getKey(block) == type.value
                    }
                    SpiritKey.Family.ITEM -> {
                        val item = itemSpots(target, env, false).firstOrNull()?.stack?.item
                        item != null && BuiltInRegistries.ITEM.getKey(item) == type.value
                    }
                    SpiritKey.Family.POTION -> entity is LivingEntity && entity.activeEffects.any {
                        it.effect.unwrapKey().orElse(null)?.identifier() == type.value
                    }
                    SpiritKey.Family.COLOR -> matchesColor(type, target, env)
                    SpiritKey.Family.ENCHANTMENT -> itemSpots(target, env, false).firstOrNull()
                        ?.let { EnchantmentSpirit.find(it.stack, type.value) } == true
                    SpiritKey.Family.BIOME -> BiomeSpirit.at(env.world, entity.blockPosition()) == type
                    else -> false
                }
            }
            else -> throw invalid(target, 0, "spirit_look_target")
        }.asActionResult
    }

    private fun matchesColor(type: SpiritKey, target: Iota, env: CastingEnvironment): Boolean {
        val stack = itemSpots(target, env, false).firstOrNull()?.stack ?: return false
        if (!stack.has(DataComponents.DYED_COLOR) && !stack.`is`(ItemTags.CAULDRON_CAN_REMOVE_DYE)) return false
        val color = DyedItemColor.getOrDefault(stack, DyedItemColor.LEATHER_COLOR) and 0xffffff
        return type.rgb() == color
    }

    private fun lookup(spirit: SpiritKey, entity: Boolean): SpiritKey? {
        var current = spirit
        val seen = mutableSetOf<SpiritKey>()
        while (current.family == SpiritKey.Family.SPECIAL) {
            if (!seen.add(current)) return null
            current = SpecialSpirit.find(current.value)?.look(entity) ?: return null
        }
        return current
    }
}

internal object ExtractSpirit : SpellAction {
    override val argc = 3
    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val entity = args.getEntity(env.world, 0, argc)
        env.assertEntityInRange(entity)
        val crystal = itemSpots(args[1], env, false).firstOrNull { it.stack.item is Crystal }
            ?: throw invalid(args[1], 1, "extractor_item")
        val extractor = crystal.stack.get(Hexlink.EXTRACTOR.get())
        val plan = extractor?.let { plan(it, args[0], entity, env, emptySet()) }
            ?: throw invalid(args[0], 2, "not_extractable_target")
        val target = spiritSpots(args[2], env, true).firstOrNull { it.space(plan.spirit) > 0 }
            ?: throw invalid(args[2], 0, "no_spirit_space")
        val count = minOf(plan.available, target.space(plan.spirit))
        val effect = render {
            if (crystal.current() && target.current() && plan.valid() && env.isEntityInRange(entity)) {
                plan.consume(count)
                target.adjust(plan.spirit, count)
            }
        }
        return SpellAction.Result(effect, plan.cost.toLong(),
            listOf(entity.position(), crystal.pos, target.pos).map { ParticleSpray.burst(it, 1.0, 1) })
    }

    private fun plan(
        id: Identifier, datum: Iota, entity: Entity, env: CastingEnvironment, visited: Set<Identifier>,
        compositeCost: Int? = null,
    ): Extraction? {
        if (id in visited) return null
        val material = MaterialExtractors.get(id)
        if (material == null) {
            val rule = EntityExtractors.get(id)?.takeIf { it.accepts(entity) } ?: return null
            return Extraction(SpiritKey.entity(BuiltInRegistries.ENTITY_TYPE.getKey(entity.type)),
                1, compositeCost ?: rule.cost, { rule.accepts(entity) }) { entity.remove(Entity.RemovalReason.KILLED) }
        }
        val cost = compositeCost ?: material.cost
        return material.choices.firstNotNullOfOrNull { choice ->
            when (choice) {
                is ExtractorChoice.Reference -> plan(choice.id, datum, entity, env, visited + id, cost)
                is ExtractorChoice.BiomeMaterial -> biomePlan(datum, entity, env, cost, choice.rule)
                is ExtractorChoice.Family -> when (choice.type) {
                    SpiritKey.Family.ITEM -> choice.itemRule?.let { itemPlan(datum, env, cost, it) }
                    SpiritKey.Family.BLOCK -> blockPlan(datum, env, cost)
                    SpiritKey.Family.POTION -> potionPlan(datum, env, cost)
                    SpiritKey.Family.ENCHANTMENT -> enchantmentPlan(datum, env, cost)
                    SpiritKey.Family.BIOME -> biomePlan(datum, entity, env, cost)
                    else -> null
                }
            }
        }
    }

    private fun biomePlan(
        datum: Iota, entity: Entity, env: CastingEnvironment, cost: Int, rule: BiomeSpirit.ExtractionRule? = null,
    ): Extraction? {
        val key = BiomeSpirit.at(env.world, entity.blockPosition()) ?: return null
        val stillInBiome = { BiomeSpirit.at(env.world, entity.blockPosition()) == key }
        if (rule == null) return Extraction(key, 1, cost, stillInBiome) {}
        val slot = itemSpots(datum, env, false).firstOrNull()?.takeIf { rule.accepts(it.stack) } ?: return null
        return Extraction(key, slot.stack.count, cost, { stillInBiome() && slot.current() && rule.accepts(slot.stack) }) { count ->
            slot.store(slot.stack.copyWithCount(slot.stack.count - count))
        }
    }

    private fun enchantmentPlan(datum: Iota, env: CastingEnvironment, cost: Int): Extraction? {
        val slot = itemSpots(datum, env, false).firstOrNull() ?: return null
        val extraction = EnchantmentSpirit.extract(slot.stack) ?: return null
        return Extraction(extraction.key, extraction.count, cost, slot::current) { count ->
            slot.store(extraction.consumed(count))
        }
    }

    private data class Extraction(
        val spirit: SpiritKey, val available: Int, val cost: Int, val valid: () -> Boolean, val consume: (Int) -> Unit,
    )

    private fun itemPlan(datum: Iota, env: CastingEnvironment, cost: Int, rule: ItemSpirit.ExtractionRule): Extraction? {
        val slot = itemSpots(datum, env, false).firstOrNull() ?: return null
        val stack = slot.stack
        if (stack.item is BlockItem) return null
        val yield = rule.yield(stack)
        val key = SpiritKey(SpiritKey.Family.ITEM, BuiltInRegistries.ITEM.getKey(stack.item))
        return Extraction(key, stack.count * yield, cost, slot::current) { count ->
            slot.store(stack.copyWithCount(stack.count - ((count - 1) / yield + 1)))
        }
    }

    private fun blockPlan(datum: Iota, env: CastingEnvironment, cost: Int): Extraction? {
        val slot = itemSpots(datum, env, false).firstOrNull() ?: return null
        val item = slot.stack.item as? BlockItem ?: return null
        val key = SpiritKey(SpiritKey.Family.BLOCK, BuiltInRegistries.BLOCK.getKey(item.block))
        return Extraction(key, slot.stack.count, cost, slot::current) { count ->
            slot.store(slot.stack.copyWithCount(slot.stack.count - count))
        }
    }

    private fun potionPlan(datum: Iota, env: CastingEnvironment, cost: Int): Extraction? {
        val slot = itemSpots(datum, env, false).firstOrNull() ?: return null
        val stack = slot.stack
        if (!stack.`is`(Items.POTION) && !stack.`is`(Items.LINGERING_POTION) && !stack.`is`(Items.SPLASH_POTION)) return null
        val contents = stack.get(DataComponents.POTION_CONTENTS) ?: return null
        val effects = contents.allEffects.toList()
        val effect = effects.firstOrNull() ?: return null
        val key = SpiritKey(SpiritKey.Family.POTION, effect.effect.unwrapKey().orElseThrow().identifier())
        val yield = maxOf(1, effect.duration / 1200) * (effect.amplifier + 1)
        return Extraction(key, stack.count * yield, cost, slot::current) { count ->
            if (effects.size == 1) {
                slot.store(stack.copyWithCount(stack.count - ((count - 1) / yield + 1)))
            } else {
                val remainder = stack.copy()
                remainder.set(DataComponents.CUSTOM_NAME, stack.hoverName)
                remainder.set(DataComponents.POTION_CONTENTS,
                    PotionContents(Optional.empty(), Optional.of(contents.color), effects.drop(1), contents.customName()))
                slot.store(remainder)
            }
        }
    }

}

internal object TransferSpirit : SpellAction {
    override val argc = 4
    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val type = args[0].spirit(3)
        val requested = args.getIntBetween(1, 1, Int.MAX_VALUE, argc)
        val source = spiritSpots(args[2], env, true).firstOrNull { it.count(type) > 0 }
            ?: throw invalid(args[2], 1, "no_spirit_source")
        val target = spiritSpots(args[3], env, true).firstOrNull { it.identity !== source.identity && it.space(type) > 0 }
            ?: throw invalid(args[3], 0, "no_spirit_space")
        val count = minOf(requested, source.count(type), target.space(type))
        val effect = render {
            if (source.current() && target.current()) {
                source.adjust(type, -count)
                target.adjust(type, count)
            }
        }
        return SpellAction.Result(effect, 1, listOf(source.pos, target.pos).map { ParticleSpray.burst(it, 0.5, 1) })
    }
}

internal class ManifestSpirit(private val self: Boolean) : SpellAction {
    override val argc = if (self) 3 else 4

    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val offset = if (self) 0 else 1
        val type = args[offset].spirit(2)
        val requested = args.getIntBetween(offset + 1, 1, 100, argc)
        val caster = env.castingEntity as? ServerPlayer
        val unlimited = self && caster?.isCreative == true
        val available = if (self) caster?.let(::playerSpiritAccess) ?: emptySequence() else spiritSpots(args[0], env, true)
        val source = available.firstOrNull { it.count(type) > 0 }
        val count = if (unlimited) requested else minOf(requested, source?.count(type) ?: 0)
        if (count == 0) throw invalid(args[0], argc - 1, "no_spirit_source")
        val target = args.last()
        val ridden = (target as? EntityIota)?.let { it.getEntity(env.world) ?: throw MishapEntityNotFound.of(it) }
        val at = when (target) {
            is EntityIota -> ridden!!.also { env.assertEntityInRange(it) }.position()
            is Vec3Iota -> target.vec3.also(env::assertVecInRange)
            else -> throw invalid(target, 0, "not_manifestable_target")
        }
        val manifested = if (type.family == SpiritKey.Family.SPECIAL) {
            SpecialSpirit.find(type.value)?.manifestation(ridden != null)?.takeUnless { it.family == SpiritKey.Family.SPECIAL }
                ?: throw invalid(target, 0, "not_manifestable_target")
        } else type
        if (manifested.family != SpiritKey.Family.ENTITY) {
            val pos = if (manifested.family == SpiritKey.Family.BIOME && ridden != null)
                BlockPos.containing(at.subtract(0.0, 0.5, 0.0)) else BlockPos.containing(at)
            if (manifested.family == SpiritKey.Family.BIOME) {
                val biome = BiomeSpirit.resolve(env.world, manifested)
                    ?: throw invalid(target, 0, "not_manifestable_target")
                if (!BiomeSpirit.canManifest(env, pos)) throw invalid(target, 0, "not_manifestable_target")
                return SpellAction.Result(render {
                    if ((!unlimited && source?.current() != true) ||
                        (ridden != null && (ridden.isRemoved || !env.isEntityInRange(ridden) ||
                            BlockPos.containing(ridden.position().subtract(0.0, 0.5, 0.0)) != pos)) ||
                        !BiomeSpirit.canManifest(env, pos)) return@render
                    if (!unlimited) source!!.adjust(type, -count)
                    BiomeSpirit.manifest(biome, env, pos, count)
                }, count.toLong() * SpiritManifestationSettings.mediaCost(manifested.family),
                    listOf(ParticleSpray.burst(at, 1.0, 1)))
            }
            val dyedSlot = if (manifested.family == SpiritKey.Family.COLOR && ridden != null)
                itemSpots(target, env, false).firstOrNull { it.stack.`is`(ItemTags.CAULDRON_CAN_REMOVE_DYE) } else null
            if (manifested.family == SpiritKey.Family.ENCHANTMENT) {
                val slot = itemSpots(target, env, false).firstOrNull()
                    ?: throw invalid(target, 0, "not_manifestable_target")
                val enchantment = env.world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                    .get(ResourceKey.create(Registries.ENCHANTMENT, manifested.value)).orElse(null)
                    ?: throw invalid(target, 0, "not_manifestable_target")
                val prepared = EnchantmentSpirit.prepare(slot.stack, enchantment, count)
                    ?: throw invalid(target, 0, "not_manifestable_target")
                return SpellAction.Result(render {
                    if ((!unlimited && source?.current() != true) || !slot.current() ||
                        (ridden != null && !env.isEntityInRange(ridden))) return@render
                    slot.store(prepared.result)
                    if (!unlimited) source!!.adjust(type, -prepared.count)
                }, 5L * prepared.count, listOf(ParticleSpray.burst(at, 1.0, 1)))
            }
            val rgb = manifested.rgb()
            val supportedCount = when (manifested.family) {
                SpiritKey.Family.COLOR -> when {
                    rgb == null -> 0
                    ridden == null -> count
                    dyedSlot != null -> 1
                    else -> 0
                }
                SpiritKey.Family.BLOCK -> if (ridden == null) BlockSpirit.available(manifested, env, pos, count) else 0
                SpiritKey.Family.ITEM -> if (ItemSpirit.canManifest(manifested, env, at, ridden)) count else 0
                SpiritKey.Family.POTION -> if (PotionSpirit.canManifest(manifested, ridden)) count else 0
                else -> 0
            }
            if (supportedCount == 0) throw invalid(target, 0, "not_manifestable_target")
            val cost = when {
                manifested.family == SpiritKey.Family.BLOCK -> 3
                dyedSlot != null -> 5
                else -> 1
            }
            return SpellAction.Result(render {
                if ((!unlimited && source?.current() != true) ||
                    (ridden != null && (ridden.isRemoved || !env.isEntityInRange(ridden)))) return@render
                val used = when (manifested.family) {
                    SpiritKey.Family.COLOR -> if (ridden == null) {
                        env.world.sendParticles(DustParticleOptions(rgb!!, supportedCount.toFloat()), at.x, at.y, at.z,
                            supportedCount, 0.1 * supportedCount, 0.1 * supportedCount, 0.1 * supportedCount,
                            0.1 + 0.01 * supportedCount)
                        supportedCount
                    } else if (dyedSlot?.current() == true) {
                        dyedSlot.store(dyedSlot.stack.copy().also { it.set(DataComponents.DYED_COLOR, DyedItemColor(rgb!!)) })
                        1
                    } else 0
                    SpiritKey.Family.BLOCK -> BlockSpirit.manifest(manifested, env, pos, supportedCount)
                    SpiritKey.Family.ITEM -> ItemSpirit.manifest(manifested, env, at, ridden, supportedCount)
                    SpiritKey.Family.POTION -> PotionSpirit.manifest(manifested, env, at, ridden, supportedCount)
                    else -> 0
                }
                if (!unlimited && used > 0) source!!.adjust(type, -used)
            }, cost.toLong() * supportedCount, listOf(ParticleSpray.burst(at, 1.0, 1)))
        }
        val mob = BuiltInRegistries.ENTITY_TYPE.getOptional(manifested.value).orElse(null)
            ?.takeIf { it.canSummon() } ?: throw invalid(args[offset], 2, "not_manifestable_target")
        val effect = render {
            if ((source == null && !unlimited) || (source != null && !source.current()) ||
                (ridden != null && (ridden.isRemoved || !env.isEntityInRange(ridden)))) return@render
            var riding = ridden
            var spawned = 0
            repeat(count) {
                val entity = mob.create(env.world, EntitySpawnReason.MOB_SUMMONED) ?: return@repeat
                entity.setPos(riding?.position() ?: at)
                if (riding != null) entity.deltaMovement = riding.deltaMovement
                if (env.world.addFreshEntity(entity)) {
                    spawned++
                    if (riding != null) {
                        riding.startRiding(entity)
                        riding = entity
                    }
                }
            }
            if (!unlimited && spawned != 0) source!!.adjust(type, -spawned)
        }
        return SpellAction.Result(effect, count.toLong() * SpiritManifestationSettings.mediaCost(manifested.family),
            listOf(ParticleSpray.burst(at, 1.0, 1)))
    }
}

internal class ReadSpirit(private val self: Boolean) : ConstMediaAction {
    override val argc = if (self) 0 else 1
    override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
        val last = sources(self, args, env).firstNotNullOfOrNull { it.last() }
        return listOf(last?.let(SpiritIota::of) ?: NullIota())
    }
}

internal object ReadAllSpirits : ConstMediaAction {
    override val argc = 1
    override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> =
        listOf(ListIota(sources(false, args, env).flatMap { it.entries() }
            .map { it.spirit }.distinct().map(SpiritIota::of).toList()))
}

internal class CountSpirit(private val self: Boolean) : ConstMediaAction {
    override val argc = if (self) 1 else 2
    override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
        val type = args.last().spirit(0)
        val count = sources(self, args, env).map { it.count(type) }.firstOrNull { it > 0 } ?: 0
        return listOf(DoubleIota(count.toDouble()))
    }
}

private fun sources(self: Boolean, args: List<Iota>, env: CastingEnvironment): Sequence<SpiritAccess> =
    if (self) (env.castingEntity as? ServerPlayer)?.let(::playerSpiritAccess) ?: emptySequence()
    else spiritSpots(args[0], env, true)
