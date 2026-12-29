package com.diegonmarcos.cloudme.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #2471 Performance > Gym: parity with the Gym page of the ticket's asset, the tier arithmetic, the day's logs and the top menu's tree. */
@RunWith(RobolectricTestRunner::class)
class Gym2471Test {
    private val gym = GymDecl.parse(HealthTestData.text("data/health/health_gym.json"))

    @Test fun `every muscle, exercise, tier and control of the source page is declared`() {
        assertEquals(listOf("chest", "back", "shoulders", "quads", "hamstrings", "biceps", "triceps", "calves"), gym.muscles.map { it.id })
        assertEquals(listOf(6, 5, 5, 5, 4, 4, 4, 3), gym.muscles.map { it.exercises.size })
        for (m in gym.muscles) assertEquals(listOf("Beginner", "Good", "Advanced", "Adv Max", "Elite"), m.tiers.map { it.name })
        assertEquals(listOf("all", "free-weights", "benches", "machines"), gym.filters.map { it.id })
        assertEquals(5, gym.legend.size)
        assertEquals(5, gym.ratings.size)
        assertEquals(listOf("chest", "back", "shoulders", "biceps", "triceps"), gym.sample.map { it.muscle })
        assertEquals(80.0, gym.defaultBodyweight, 0.0)
    }

    @Test fun `a working weight stands where the source page puts it`() {
        val chest = gym.muscles.first()
        assertEquals("Not Logged", GymMath.standing(chest, 0.0, 80.0).name)
        assertEquals("Advanced", GymMath.standing(chest, 32.0, 80.0).name)
        assertEquals("Adv Max", GymMath.standing(chest, 32.0, 80.0).nextName)
        assertEquals("42", GymMath.kg(GymMath.standing(chest, 32.0, 80.0).nextKg))
        assertEquals("Entry / Below Tier 1", GymMath.standing(chest, 5.0, 80.0).name)
        assertEquals("Elite Maxed", GymMath.standing(chest, 60.0, 80.0).nextName)
        assertEquals("0.40", GymMath.two(0.4))
    }

    @Test fun `the page shows today's logs and the store keeps the older days`() {
        val old = GymLog("2026-01-01", "chest", 20.0, 10, "db-bench-press", 1)
        val now = GymLog("2026-01-02", "back", 34.0, 9, "one-arm-db-row", 2)
        assertEquals(setOf("back"), GymMath.day(listOf(old, now), "2026-01-02").keys)
        val d = HealthUserData(gymBodyweight = 75.0, gymLogs = listOf(old, now))
        assertEquals(d, HealthUserData.fromJson(d.toJson()))
    }

    @Test fun `the menu reaches every node of its tree from the root`() {
        val tree = PageNode("pers", "Pers", listOf(PageNode("trk-health", "Health", listOf(PageNode("group:Performance", "Performance", listOf(PageNode("gym", "Gym")))))))
        assertEquals(listOf("Pers", "Health", "Performance", "Gym"), tree.pathTo("gym").map { it.label })
        assertNotNull(tree.pathTo("pers").single())
        assertEquals(emptyList<PageNode>(), tree.pathTo("nope"))
    }
}
