package phonon.nodes.objects

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sun.misc.Unsafe
import java.util.UUID

/**
 * Tests for the unordered town and nation pairs used as map keys for
 * treaties, truces, and alliance and enemy lookups. A pair must match the
 * same two towns or nations given in either order.
 */
class DiplomacyPairTest {
    private val unsafe: Unsafe = Unsafe::class.java.getDeclaredField("theUnsafe").let {
        it.isAccessible = true
        it.get(null) as Unsafe
    }

    /**
     * The Town constructor creates an income inventory through
     * Bukkit.createInventory, which needs a running server. The pairs only
     * use a town's identity and its uuid hash code, so the town is allocated
     * without running the constructor and only uuid and name are set.
     */
    private fun town(name: String, uuid: UUID = UUID.randomUUID()): Town {
        val town = unsafe.allocateInstance(Town::class.java) as Town
        for ((field, value) in listOf("uuid" to uuid, "name" to name)) {
            Town::class.java.getDeclaredField(field).apply { isAccessible = true }.set(town, value)
        }
        return town
    }

    private fun nation(name: String): Nation = Nation(UUID.randomUUID(), name, town("$name capital"))

    @Test
    fun `town pairs with the same towns in either order are equal`() {
        val a = town("a")
        val b = town("b")

        assertEquals(TownPair(a, b), TownPair(b, a))
        assertEquals(TownPair(b, a), TownPair(a, b))
    }

    @Test
    fun `town pairs with the same towns in either order have the same hash code`() {
        val a = town("a")
        val b = town("b")

        assertEquals(TownPair(a, b).hashCode(), TownPair(b, a).hashCode())
    }

    @Test
    fun `town pairs sharing only one town are not equal`() {
        val a = town("a")
        val b = town("b")
        val c = town("c")

        assertNotEquals(TownPair(a, b), TownPair(a, c))
        assertNotEquals(TownPair(a, b), TownPair(c, b))
    }

    @Test
    fun `town pairs compare towns by identity, not by uuid or name`() {
        val a = town("same")
        val b = town("other")
        val lookalike = town("same", a.uuid)

        assertEquals(TownPair(a, b).hashCode(), TownPair(lookalike, b).hashCode())
        assertNotEquals(TownPair(a, b), TownPair(lookalike, b))
    }

    @Test
    fun `a town pair is not equal to a nation pair or null`() {
        val pair = TownPair(town("a"), town("b"))

        assertFalse(pair.equals(NationPair(nation("x"), nation("y"))))
        assertFalse(pair.equals(null))
    }

    @Test
    fun `a map keyed by town pair finds an entry with the towns reversed`() {
        val a = town("a")
        val b = town("b")
        val c = town("c")
        val map: HashMap<TownPair, String> = hashMapOf(TownPair(a, b) to "treaty")

        assertEquals("treaty", map[TownPair(b, a)])
        assertNull(map[TownPair(a, c)])
    }

    @Test
    fun `a set of town pairs keeps one entry for both orders`() {
        val a = town("a")
        val b = town("b")
        val pairs: HashSet<TownPair> = hashSetOf()

        pairs.add(TownPair(a, b))
        pairs.add(TownPair(b, a))

        assertEquals(1, pairs.size)
        assertTrue(pairs.remove(TownPair(b, a)))
        assertTrue(pairs.isEmpty())
    }

    @Test
    fun `nation pairs with the same nations in either order are equal`() {
        val x = nation("x")
        val y = nation("y")

        assertEquals(NationPair(x, y), NationPair(y, x))
        assertEquals(NationPair(y, x), NationPair(x, y))
    }

    @Test
    fun `nation pairs with the same nations in either order have the same hash code`() {
        val x = nation("x")
        val y = nation("y")

        assertEquals(NationPair(x, y).hashCode(), NationPair(y, x).hashCode())
    }

    @Test
    fun `nation pairs sharing only one nation are not equal`() {
        val x = nation("x")
        val y = nation("y")
        val z = nation("z")

        assertNotEquals(NationPair(x, y), NationPair(x, z))
        assertNotEquals(NationPair(x, y), NationPair(z, y))
    }

    @Test
    fun `a set of nation pairs keeps one entry for both orders`() {
        val x = nation("x")
        val y = nation("y")
        val pairs: HashSet<NationPair> = hashSetOf()

        pairs.add(NationPair(x, y))
        pairs.add(NationPair(y, x))

        assertEquals(1, pairs.size)
        assertTrue(pairs.contains(NationPair(y, x)))
    }
}
