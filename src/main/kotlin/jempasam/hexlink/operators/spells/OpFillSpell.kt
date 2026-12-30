package jempasam.hexlink.operators.spells

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getEntity
import at.petrak.hexcasting.api.casting.getList
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapBadEntity
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import at.petrak.hexcasting.api.casting.mishaps.MishapOthersName
import at.petrak.hexcasting.api.misc.MediaConstants
import jempasam.hexlink.entitySlot
import jempasam.hexlink.item.functionnality.SpellHolderItem
import jempasam.hexlink.item.functionnality.encodeSpell
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer

internal object OpFillSpell : SpellAction {
    override val argc = 2

    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val entity = args.getEntity(env.world, 0, argc)
        val spell = args.getList(1, argc).toList()
        env.assertEntityInRange(entity)
        val slot = entitySlot(entity)?.takeIf { it.stack.item is SpellHolderItem }
            ?: throw MishapBadEntity(entity, Component.translatable("hexlink.mishap.spell_holder"))
        val holder = slot.stack.item as SpellHolderItem
        MishapOthersName.getTrueNameMishapFromArgs(env.world, spell, env.castingEntity as? ServerPlayer)?.let { throw it }
        val serialized = encodeSpell(spell, env.world.registryAccess())
            ?: throw MishapInvalidIota(args[1], 0, Component.translatable("hexlink.mishap.serializable_spell"))

        return SpellAction.Result(object : RenderedSpell {
            override fun cast(env: CastingEnvironment) {
                if (!slot.current()) return
                val copy = slot.stack.copy()
                holder.setSpellNbt(copy, serialized.copy())
                if (slot.current()) slot.store(copy)
            }
        }, MediaConstants.CRYSTAL_UNIT, listOf(ParticleSpray.burst(slot.pos, 0.5, 6)))
    }
}
