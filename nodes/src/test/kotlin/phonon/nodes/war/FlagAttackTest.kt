package phonon.nodes.war

import net.kyori.adventure.text.TextComponent
import org.bukkit.Bukkit
import org.bukkit.Chunk
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Server
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.boss.BossBar
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.plugin.PluginManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import phonon.nodes.Nodes
import phonon.nodes.objects.Coord
import phonon.nodes.objects.OreSampler
import phonon.nodes.objects.Territory
import phonon.nodes.objects.TerritoryChunk
import phonon.nodes.objects.TerritoryId
import phonon.nodes.objects.TerritoryIdArray
import phonon.nodes.objects.Town
import sun.misc.Unsafe
import java.lang.reflect.Proxy
import java.util.EnumMap
import java.util.UUID

/**
 * Tests for finishing a war flag attack on a chunk that is not the core of
 * its territory, and for the flag's two armor stand labels. Server objects
 * are proxies that record what the plugin does with them.
 */
class FlagAttackTest {
    private val unsafe: Unsafe = Unsafe::class.java.getDeclaredField("theUnsafe").let {
        it.isAccessible = true
        it.get(null) as Unsafe
    }

    private val broadcasts: ArrayList<String> = arrayListOf()
    private val spawnHeights: ArrayList<Double> = arrayListOf()
    private var minimapRenders = 0

    private val coord = Coord(3, 4)
    private val owner = town("owner")
    private val occupier = town("occupier")
    private val enemy = town("enemy")

    /**
     * Proxy of a server interface. Methods without a handler do nothing and
     * return null, false, or 0.
     */
    private inline fun <reified T> stub(handlers: Map<String, (Array<out Any?>) -> Any?> = mapOf()): T = Proxy.newProxyInstance(
        T::class.java.classLoader,
        arrayOf(T::class.java),
    ) { proxy, method, args ->
        val handler = handlers[method.name]
        when {
            handler != null -> handler(args ?: arrayOf())
            method.name == "equals" -> proxy === args[0]
            method.name == "hashCode" -> System.identityHashCode(proxy)
            method.name == "toString" -> "stub ${T::class.java.simpleName}"
            method.returnType == Boolean::class.javaPrimitiveType -> false
            method.returnType == Int::class.javaPrimitiveType -> 0
            else -> null
        }
    } as T

    /**
     * Create an object without its constructor, which needs a running server
     * for Town (income inventory) and Attack (scheduled task).
     */
    private inline fun <reified T> allocate(vararg fields: Pair<String, Any>): T {
        val instance = unsafe.allocateInstance(T::class.java)
        for ((field, value) in fields) {
            T::class.java.getDeclaredField(field).apply { isAccessible = true }.set(instance, value)
        }
        return instance as T
    }

    private fun town(name: String): Town = allocate("uuid" to UUID.randomUUID(), "name" to name)

    private fun setServer(server: Server?) {
        Bukkit::class.java.getDeclaredField("server").apply { isAccessible = true }.set(null, server)
    }

    private fun world(): World = stub(
        mapOf(
            "getChunkAt" to { _ -> stub<Chunk>() },
            "spawn" to { args ->
                spawnHeights.add((args[0] as Location).y)
                stub<ArmorStand>(mapOf("getPersistentDataContainer" to { _ -> stub<PersistentDataContainer>() }))
            },
        ),
    )

    private fun armorstand(y: Double): AttackArmorStand {
        val world = world()
        return AttackArmorStand(allocate<Attack>(), world, Location(world, 0.5, y, 0.5))
    }

    private fun attackBy(town: Town): Attack = allocate(
        "attacker" to UUID.randomUUID(),
        "town" to town,
        "coord" to coord,
        "flagBase" to stub<Block>(),
        "flagBlock" to stub<Block>(),
        "flagTorch" to stub<Block>(),
        "skyBeaconColorBlocks" to listOf<Block>(),
        "skyBeaconWireframeBlocks" to listOf<Block>(),
        "progressBar" to stub<BossBar>(),
        "armorstand" to armorstand(64.0),
    )

    /**
     * Register the chunk under attack, in a territory owned by `owner` whose
     * core is a different chunk.
     */
    private fun chunk(territoryOccupier: Town?, chunkOccupier: Town?, attacker: Town): TerritoryChunk {
        val core = Coord(0, 0)
        val territory = Territory(
            id = TerritoryId(1),
            name = "",
            color = 0,
            core = core,
            chunks = listOf(core, coord),
            bordersWilderness = false,
            neighbors = TerritoryIdArray(intArrayOf()),
            resourceNodes = listOf(),
            cost = 0,
            income = EnumMap(Material::class.java),
            incomeSpawnEgg = EnumMap(EntityType::class.java),
            ores = OreSampler(arrayListOf()),
            crops = EnumMap(Material::class.java),
            animals = EnumMap(EntityType::class.java),
            attackerTimeMultiplier = 1.0,
            defenderTimeMultiplier = 1.0,
            town = owner,
            occupier = territoryOccupier,
        )
        val chunk = TerritoryChunk(coord, territory, attacker, chunkOccupier)
        Nodes.territoryChunks[coord] = chunk
        if (chunkOccupier !== null) {
            FlagWar.occupiedChunks.add(coord)
        }
        return chunk
    }

    @BeforeEach
    fun installServer() {
        setServer(
            stub<Server>(
                mapOf(
                    "getPluginManager" to { _ -> stub<PluginManager>() },
                    "broadcast" to { args ->
                        broadcasts.add((args[0] as TextComponent).content())
                        0
                    },
                    "getOnlinePlayers" to { _ ->
                        minimapRenders += 1
                        listOf<Player>()
                    },
                ),
            ),
        )
    }

    @AfterEach
    fun cleanup() {
        setServer(null)
        Nodes.territoryChunks.clear()
        FlagWar.occupiedChunks.clear()
        FlagWar.needsSave = false
    }

    @Test
    fun `an occupying town retaking a chunk clears it and names the town it was retaken from`() {
        val chunk = chunk(territoryOccupier = occupier, chunkOccupier = enemy, attacker = occupier)

        FlagWar.finishAttack(attackBy(occupier))

        assertNull(chunk.attacker)
        assertNull(chunk.occupier)
        assertFalse(FlagWar.occupiedChunks.contains(coord))
        assertEquals(1, broadcasts.size)
        assertTrue(broadcasts[0].endsWith("defended chunk (3, 4) against enemy!"), broadcasts[0])
        assertEquals(1, minimapRenders)
    }

    @Test
    fun `the owning town retaking a chunk clears it and names the town it was retaken from`() {
        val chunk = chunk(territoryOccupier = null, chunkOccupier = enemy, attacker = owner)

        FlagWar.finishAttack(attackBy(owner))

        assertNull(chunk.attacker)
        assertNull(chunk.occupier)
        assertFalse(FlagWar.occupiedChunks.contains(coord))
        assertEquals(1, broadcasts.size)
        assertTrue(broadcasts[0].endsWith("defended chunk (3, 4) against enemy!"), broadcasts[0])
    }

    @Test
    fun `an enemy town capturing a chunk occupies it`() {
        val chunk = chunk(territoryOccupier = null, chunkOccupier = null, attacker = enemy)

        FlagWar.finishAttack(attackBy(enemy))

        assertNull(chunk.attacker)
        assertEquals("enemy", chunk.occupier?.name)
        assertTrue(FlagWar.occupiedChunks.contains(coord))
        assertEquals(1, broadcasts.size)
        assertTrue(broadcasts[0].endsWith("captured chunk (3, 4) from owner!"), broadcasts[0])
    }

    @Test
    fun `flag labels respawn at the height they were first created at`() {
        val labels = armorstand(64.0)
        labels.respawn()
        labels.respawn()

        // town name label, then progress label, for each spawn
        assertEquals(listOf(64.0, 63.75, 64.0, 63.75, 64.0, 63.75), spawnHeights)
    }
}
