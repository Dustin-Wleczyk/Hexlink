package jempasam.hexlink

import com.mojang.brigadier.exceptions.SimpleCommandExceptionType
import com.mojang.serialization.Codec
import net.minecraft.commands.Commands
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.commands.arguments.IdentifierArgument
import net.minecraft.core.UUIDUtil
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.DyeColor
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.saveddata.SavedDataType
import net.neoforged.neoforge.event.RegisterCommandsEvent
import java.util.UUID

class LevelRanks private constructor(saved: Map<Identifier, UUID>) : SavedData() {
    private val owners = linkedMapOf<Identifier, UUID>()
    private val ranks = hashMapOf<UUID, Identifier>()

    init {
        for ((rank, player) in saved.entries.sortedBy { it.key }) assign(rank, player)
    }

    fun owner(rank: Identifier): UUID? = owners[rank]
    fun rank(player: UUID): Identifier? = ranks[player]

    fun assign(rank: Identifier, owner: UUID?) {
        val previous = owners[rank]
        if (owner == previous) return
        if (previous != null) ranks.remove(previous)
        if (owner == null) owners.remove(rank)
        else {
            ranks.put(owner, rank)?.let(owners::remove)
            owners[rank] = owner
        }
        setDirty()
    }

    companion object {
        @JvmField val TEST_RANK = Hexlink.id("testrank")
        private val CODEC = Codec.unboundedMap(Identifier.CODEC, UUIDUtil.CODEC).fieldOf("ranks").codec()
            .xmap(::LevelRanks) { it.owners.toMap() }
        private val TYPE = SavedDataType(Hexlink.id("world_data"),
            { _: ServerLevel? -> LevelRanks(emptyMap()) }, { _: ServerLevel? -> CODEC })

        @JvmStatic fun get(level: ServerLevel): LevelRanks = level.dataStorage.computeIfAbsent(TYPE)

        private fun display(rank: Identifier): Component =
            Component.translatable(rank.toLanguageKey("rank")).withColor(DyeColor.YELLOW.fireworkColor)

        internal fun register(event: RegisterCommandsEvent) {
            val rank = Commands.argument("rank", IdentifierArgument.id())
                .suggests { _, builder -> builder.suggest(TEST_RANK.toString()).buildFuture() }
            fun known(id: Identifier): Identifier {
                if (id != TEST_RANK) throw SimpleCommandExceptionType(Component.translatable("argument.id.invalid")).create()
                return id
            }
            event.dispatcher.register(Commands.literal("magicrank").requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
                .then(Commands.literal("rank").then(rank.then(Commands.literal("owner")
                    .then(Commands.literal("get").executes { context ->
                        val source = context.source
                        val selected = known(IdentifierArgument.getId(context, "rank"))
                        val owner = get(source.level).owner(selected)
                        if (owner == null) {
                            source.sendSuccess({ Component.translatable("no.owner") }, false)
                            0
                        } else {
                            source.sendSuccess({
                                val name = source.server.playerList.getPlayer(owner)?.displayName ?: Component.literal(owner.toString())
                                Component.empty().append(name).append(Component.translatable("hexlink.text.is")).append(display(selected))
                            }, false)
                            1
                        }
                    })
                    .then(Commands.literal("set").then(Commands.argument("player", EntityArgument.player()).executes { context ->
                        val selected = known(IdentifierArgument.getId(context, "rank"))
                        get(context.source.level).assign(selected, EntityArgument.getPlayer(context, "player").uuid)
                        0
                    }))
                    .then(Commands.literal("clear").executes { context ->
                        val selected = known(IdentifierArgument.getId(context, "rank"))
                        get(context.source.level).assign(selected, null)
                        0
                    }))))
                .then(Commands.literal("ranks").executes { context ->
                    val source = context.source
                    source.sendSuccess({
                        val text = Component.empty()
                        get(source.level).owners.forEach { (rankId, owner) ->
                            val name = source.server.playerList.getPlayer(owner)?.displayName ?: Component.literal(owner.toString())
                            text.append(display(rankId)).append(" : ").append(name).append("\n")
                        }
                        text
                    }, false)
                    0
                }))
        }
    }
}
