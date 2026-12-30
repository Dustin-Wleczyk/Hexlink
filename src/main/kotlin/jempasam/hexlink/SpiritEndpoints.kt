package jempasam.hexlink

import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import jempasam.hexlink.entity.block.BigTabletBlockEntity
import jempasam.hexlink.entity.block.HexVortexBlockEntity
import jempasam.hexlink.item.SingleSpiritContainerItem
import jempasam.hexlink.item.ThemedCrystal
import jempasam.hexlink.spirit.SpiritKey
import at.petrak.hexcasting.api.casting.iota.EntityIota
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.Vec3Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapEntityNotFound
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.decoration.ItemFrame
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.entity.HopperBlockEntity
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

internal class SpiritSlot(val pos: Vec3, private val read: () -> ItemStack, private val replace: (ItemStack) -> Unit) {
    val stack = read()
    val bag = stack.item as? SpiritBag
    fun current() = !stack.isEmpty && read() === stack
    fun updated(type: SpiritKey, amount: Int) =
        stack.copy().also { bag!!.adjust(it, type, amount) }
    fun store(updated: ItemStack) = replace(updated)
}

internal fun entitySlot(entity: Entity): SpiritSlot? = when (entity) {
    is ItemEntity -> SpiritSlot(entity.position(), { if (entity.isRemoved) ItemStack.EMPTY else entity.item }, entity::setItem)
    is ItemFrame -> SpiritSlot(entity.position(), { if (entity.isRemoved) ItemStack.EMPTY else entity.item }, entity::setItem)
    is ServerPlayer -> SpiritSlot(entity.position(), entity::getOffhandItem) { entity.setItemInHand(InteractionHand.OFF_HAND, it) }
    else -> null
}

internal fun playerSpiritSlots(player: ServerPlayer): Sequence<SpiritSlot> = sequence {
    yield(SpiritSlot(player.position(), player::getMainHandItem) { player.setItemInHand(InteractionHand.MAIN_HAND, it) })
    yield(SpiritSlot(player.position(), player::getOffhandItem) { player.setItemInHand(InteractionHand.OFF_HAND, it) })
    val inventory = player.inventory
    for (slot in 0 until inventory.containerSize) {
        yield(SpiritSlot(player.position(), { inventory.getItem(slot) }) { inventory.setItem(slot, it) })
    }
}.distinctBy { it.stack }

internal fun itemSpots(datum: Iota, env: CastingEnvironment, playerInventory: Boolean): Sequence<SpiritSlot> = when (datum) {
    is EntityIota -> {
        val entity = datum.getEntity(env.world) ?: throw MishapEntityNotFound.of(datum)
        env.assertEntityInRange(entity)
        if (playerInventory && entity is ServerPlayer && entity === env.castingEntity) playerSpiritSlots(entity)
        else sequenceOf(entitySlot(entity)).filterNotNull()
    }
    is Vec3Iota -> {
        env.assertVecInRange(datum.vec3)
        val pos = BlockPos.containing(datum.vec3)
        val container = HopperBlockEntity.getContainerAt(env.world, pos)
        if (container != null) {
            (0 until container.containerSize).asSequence().filter { !container.getItem(it).isEmpty }.take(1).map { slot ->
                SpiritSlot(datum.vec3, { container.getItem(slot) }) {
                    container.setItem(slot, it)
                    container.setChanged()
                }
            }
        } else {
            env.world.getEntities(null, AABB(pos)) { !it.isRemoved }.asSequence().mapNotNull(::entitySlot).take(1)
        }
    }
    else -> emptySequence()
}

internal interface SpiritAccess {
    val identity: Any
    val pos: Vec3
    fun current(): Boolean
    fun count(type: SpiritKey): Int
    fun space(type: SpiritKey): Int
    fun adjust(type: SpiritKey, amount: Int)
    fun entries(): List<SpiritCount>
    fun last(): SpiritKey?
}

private class BagAccess(private val slot: SpiritSlot, private val bag: SpiritBag) : SpiritAccess {
    override val identity get() = slot.stack
    override val pos get() = slot.pos
    override fun current() = slot.current()
    override fun count(type: SpiritKey) = bag.count(slot.stack, type)
    override fun space(type: SpiritKey) = bag.space(slot.stack, type)
    override fun adjust(type: SpiritKey, amount: Int) = slot.store(slot.updated(type, amount))
    override fun entries() = bag.entries(slot.stack)
    override fun last() = entries().lastOrNull()?.spirit
}

private class VortexAccess(private val vortex: HexVortexBlockEntity, private val env: CastingEnvironment) : SpiritAccess {
    override val identity get() = vortex
    override val pos get() = Vec3.atCenterOf(vortex.blockPos)
    override fun current() = env.world.getBlockEntity(vortex.blockPos) === vortex
    override fun count(type: SpiritKey) = vortex.count(type)
    override fun space(type: SpiritKey) = vortex.remaining()
    override fun adjust(type: SpiritKey, amount: Int) = vortex.adjust(type, amount)
    override fun entries() = vortex.spirits()
    override fun last() = vortex.last()
}

private class TabletAccess(private val tablet: BigTabletBlockEntity, private val env: CastingEnvironment) : SpiritAccess {
    override val identity get() = tablet
    override val pos get() = Vec3.atCenterOf(tablet.blockPos)
    override fun current() = env.world.getBlockEntity(tablet.blockPos) === tablet
    override fun count(type: SpiritKey) = tablet.count(type)
    override fun space(type: SpiritKey) = tablet.remaining()
    override fun adjust(type: SpiritKey, amount: Int) = tablet.adjust(type, amount)
    override fun entries() = tablet.spirits()
    override fun last() = tablet.last()
}

private class SingleSpiritAccess(private val slot: SpiritSlot, private val item: SingleSpiritContainerItem) : SpiritAccess {
    override val identity get() = slot.stack
    override val pos get() = slot.pos
    override fun current() = slot.current()
    override fun count(type: SpiritKey) = if (item.spirit(slot.stack) == type) slot.stack.count else 0
    override fun space(type: SpiritKey) = if (item.spirit(slot.stack) == null && slot.stack.count == 1) 1 else 0
    override fun adjust(type: SpiritKey, amount: Int) {
        val stack = slot.stack.copy()
        if (amount > 0) stack.set(Hexlink.SPIRIT_VALUE.get(), type) else stack.shrink(-amount)
        slot.store(stack)
    }
    override fun entries() = item.spirit(slot.stack)?.let { listOf(SpiritCount(it, slot.stack.count)) } ?: emptyList()
    override fun last() = item.spirit(slot.stack)
}

private class ThemedCrystalAccess(
    private val slot: SpiritSlot, private val item: ThemedCrystal, private val level: ServerLevel,
) : SpiritAccess {
    override val identity get() = slot.stack
    override val pos get() = slot.pos
    override fun current() = slot.current()
    override fun count(type: SpiritKey) = if (type in item.spirits(slot.stack)) item.remaining(slot.stack) else 0
    override fun space(type: SpiritKey) =
        if (item.spirits(slot.stack).size in 1 until ThemedCrystal.MAX_SPIRITS) 1 else 0

    override fun adjust(type: SpiritKey, amount: Int) {
        if (amount < 0 && !item.haunted) return
        val updated = slot.stack.copy()
        if (amount > 0) item.store(updated, type) else item.withdraw(updated, -amount)
        slot.store(updated)
    }

    override fun entries() = item.visibleSpirits(slot.stack, level.gameTime / 20).map { SpiritCount(it, 1) }
    override fun last() = entries().firstOrNull()?.spirit
}

private fun access(slot: SpiritSlot, level: ServerLevel): SpiritAccess? = when (val item = slot.stack.item) {
    is SpiritBag -> BagAccess(slot, item)
    is SingleSpiritContainerItem -> SingleSpiritAccess(slot, item)
    is ThemedCrystal -> ThemedCrystalAccess(slot, item, level)
    else -> null
}

internal fun playerSpiritAccess(player: ServerPlayer): Sequence<SpiritAccess> =
    playerSpiritSlots(player).mapNotNull { access(it, player.level()) }

internal fun spiritSpots(datum: Iota, env: CastingEnvironment, playerInventory: Boolean): Sequence<SpiritAccess> {
    if (datum is Vec3Iota) {
        env.assertVecInRange(datum.vec3)
        when (val endpoint = env.world.getBlockEntity(BlockPos.containing(datum.vec3))) {
            is HexVortexBlockEntity -> return sequenceOf(VortexAccess(endpoint, env))
            is BigTabletBlockEntity -> return sequenceOf(TabletAccess(endpoint, env))
        }
    }
    return itemSpots(datum, env, playerInventory).mapNotNull { access(it, env.world) }
}
