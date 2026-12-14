package dev.nullsect0r.blindspot.core

import dev.nullsect0r.blindspot.core.avoid.AvoidancePlanner
import dev.nullsect0r.blindspot.core.avoid.DetourBudget
import dev.nullsect0r.blindspot.core.avoid.OptionKind
import dev.nullsect0r.blindspot.core.avoid.PlanSettings
import dev.nullsect0r.blindspot.core.avoid.PlanStage
import dev.nullsect0r.blindspot.core.avoid.RoadClass
import dev.nullsect0r.blindspot.core.avoid.UnavoidableReason
import dev.nullsect0r.blindspot.core.geo.CameraIndex
import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.core.model.ZoneSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AvoidancePlannerTest {
    private fun cam(g: GridEngine, id: String, x: Double, y: Double, vararg dirs: Double) =
        Camera(id, g.at(x, y), directions = dirs.toList())

    /** Main street y=0 from x=0 to 2000; a side street at y=400 joined at both ends; optional middle link at x=1000. */
    private fun ladder(): GridEngine = GridEngine().apply {
        val m = (0..4).map { node(it * 500.0, 0.0) }
        val s = (0..4).map { node(it * 500.0, 400.0) }
        path(*m.toIntArray()); path(*s.toIntArray())
        road(m[0], s[0]); road(m[4], s[4])
    }

    @Test fun fewestCrossesNoAvoidableZone() {
        val g = ladder()
        val idx = CameraIndex(listOf(cam(g, "c1", 1000.0, 0.0)), ZoneSettings())
        val plan = AvoidancePlanner(g, idx, PlanSettings(budget = DetourBudget.NO_LIMIT)).plan(listOf(g.at(0.0, 0.0), g.at(2000.0, 0.0)))
        assertEquals(1, plan.option(OptionKind.FASTEST)!!.cameras)
        val fewest = assertNotNull(plan.option(OptionKind.FEWEST))
        assertEquals(0, fewest.cameras)
        assertEquals(OptionKind.FEWEST, plan.selected)
        assertTrue(plan.unavoidable.isEmpty())
        assertTrue(fewest.extraS > 0)
    }

    @Test fun overBudgetFallsBackAndSaysBy() {
        val g = ladder() // the side street is +40 %
        val idx = CameraIndex(listOf(cam(g, "c1", 1000.0, 0.0)), ZoneSettings())
        val plan = AvoidancePlanner(g, idx, PlanSettings(budget = DetourBudget(30.0, null))).plan(listOf(g.at(0.0, 0.0), g.at(2000.0, 0.0)))
        val over = assertNotNull(plan.fewestOverBudgetS)
        assertTrue(over > 0)
        assertTrue(plan.selected != OptionKind.FEWEST)
        assertEquals(false, plan.option(OptionKind.FEWEST)!!.withinBudget)
    }

    @Test fun budgetRelaxesMotorwayCamerasFirst() {
        val g = GridEngine().apply {
            val a = node(0.0, 0.0); val m1 = node(1000.0, 0.0); val m2 = node(2000.0, 0.0); val s1 = node(3000.0, 0.0); val b = node(4000.0, 0.0)
            road(a, m1, 100.0, RoadClass.MOTORWAY); road(m1, m2, 100.0, RoadClass.MOTORWAY)
            road(m2, s1, 50.0, RoadClass.SECONDARY); road(s1, b, 50.0, RoadClass.SECONDARY)
            // A slow way round the motorway camera...
            val u1 = node(0.0, 1500.0); val u2 = node(1000.0, 1500.0)
            path(a, u1, u2, m1, kmh = 30.0)
            // ...and a cheap one round the secondary camera.
            val d1 = node(2000.0, 300.0); val d2 = node(3000.0, 300.0)
            path(m2, d1, d2, s1, kmh = 50.0)
        }
        val idx = CameraIndex(listOf(cam(g, "motorway", 500.0, 0.0), cam(g, "secondary", 2500.0, 0.0)), ZoneSettings())
        val plan = AvoidancePlanner(g, idx, PlanSettings(budget = DetourBudget(30.0, null))).plan(listOf(g.at(0.0, 0.0), g.at(4000.0, 0.0)))
        assertEquals(0, plan.option(OptionKind.FEWEST)!!.cameras)
        val balanced = assertNotNull(plan.option(OptionKind.BALANCED))
        assertEquals(listOf("motorway"), balanced.hits.map { it.camera.id })
        assertTrue(balanced.withinBudget)
        assertEquals(OptionKind.BALANCED, plan.selected)
    }

    @Test fun destinationInsideAZoneIsUnavoidable() {
        val g = ladder()
        val idx = CameraIndex(listOf(cam(g, "c1", 1000.0, 0.0), cam(g, "dest", 2000.0, 20.0)), ZoneSettings())
        val plan = AvoidancePlanner(g, idx, PlanSettings(budget = DetourBudget.NO_LIMIT)).plan(listOf(g.at(0.0, 0.0), g.at(2000.0, 0.0)))
        val fewest = plan.option(OptionKind.FEWEST)!!
        assertEquals(listOf("dest"), fewest.hits.map { it.camera.id })
        assertEquals(UnavoidableReason.AT_DESTINATION, plan.unavoidable.single().reason)
    }

    @Test fun theOnlyBridgeIsUnavoidable() {
        val g = GridEngine().apply {
            val w = (0..2).map { node(it * 500.0, 0.0) }; val e = (0..2).map { node(2000.0 + it * 500.0, 0.0) }
            path(*w.toIntArray()); path(*e.toIntArray())
            road(w[2], e[0]) // the bridge, 1000..2000
            val w2 = node(0.0, 400.0); val w3 = node(1000.0, 400.0); path(w[0], w2, w3, w[2])
        }
        val idx = CameraIndex(listOf(cam(g, "bridge", 1500.0, 0.0), cam(g, "town", 500.0, 0.0)), ZoneSettings())
        val plan = AvoidancePlanner(g, idx, PlanSettings(budget = DetourBudget.NO_LIMIT)).plan(listOf(g.at(0.0, 0.0), g.at(3000.0, 0.0)))
        val fewest = plan.option(OptionKind.FEWEST)!!
        assertEquals(listOf("bridge"), fewest.hits.map { it.camera.id })
        assertEquals(UnavoidableReason.NO_WAY_AROUND, plan.unavoidable.single { it.camera.id == "bridge" }.reason)
    }

    @Test fun nudgeFallbackFindsTheSideStreet() {
        val g = ladder()
        val idx = CameraIndex(listOf(cam(g, "c1", 1000.0, 0.0)), ZoneSettings())
        val stages = ArrayList<PlanStage>()
        // No exclusion rounds: only the waypoint nudge can get round the camera.
        val plan = AvoidancePlanner(g, idx, PlanSettings(budget = DetourBudget.NO_LIMIT, maxRounds = 0))
            .plan(listOf(g.at(0.0, 0.0), g.at(2000.0, 0.0))) { stages += it }
        assertEquals(0, plan.option(OptionKind.FEWEST)!!.cameras)
        assertTrue(stages.any { it is PlanStage.Nudging })
    }

    @Test fun nudgesStopAtFifteen() {
        val g = GridEngine().apply { path(node(0.0, 0.0), node(1000.0, 0.0), node(2000.0, 0.0)) }
        val idx = CameraIndex(listOf(cam(g, "c1", 1000.0, 0.0)), ZoneSettings())
        val stages = ArrayList<PlanStage>()
        AvoidancePlanner(g, idx, PlanSettings(budget = DetourBudget.NO_LIMIT, maxRounds = 0))
            .plan(listOf(g.at(0.0, 0.0), g.at(2000.0, 0.0))) { stages += it }
        assertTrue(stages.filterIsInstance<PlanStage.Nudging>().size <= 15)
    }

    @Test fun directionalWedgeOnlyCatchesWhatItFaces() {
        val g = ladder()
        val start = g.at(0.0, 0.0); val end = g.at(2000.0, 0.0)
        // 50 m south of the street. Facing away (south): the street is outside the wedge and the 15 m pole disc.
        val away = CameraIndex(listOf(cam(g, "c", 1000.0, -50.0, 180.0)), ZoneSettings())
        assertEquals(0, AvoidancePlanner(g, away).plan(listOf(start, end)).option(OptionKind.FASTEST)!!.cameras)
        val facing = CameraIndex(listOf(cam(g, "c", 1000.0, -50.0, 0.0)), ZoneSettings())
        assertEquals(1, AvoidancePlanner(g, facing).plan(listOf(start, end)).option(OptionKind.FASTEST)!!.cameras)
        // Directional zones off: every camera is a disc.
        val off = CameraIndex(listOf(cam(g, "c", 1000.0, -50.0, 180.0)), ZoneSettings(directional = false))
        assertEquals(1, AvoidancePlanner(g, off).plan(listOf(start, end)).option(OptionKind.FASTEST)!!.cameras)
    }

    @Test fun multiStopJoinsLegs() {
        val g = ladder()
        val idx = CameraIndex(listOf(cam(g, "c1", 1500.0, 0.0)), ZoneSettings())
        val plan = AvoidancePlanner(g, idx, PlanSettings(budget = DetourBudget.NO_LIMIT))
            .plan(listOf(g.at(0.0, 0.0), g.at(1000.0, 400.0), g.at(2000.0, 0.0)))
        val f = plan.chosen
        assertEquals(2, f.legRaws.size)
        assertEquals(0, f.cameras)
        assertTrue(f.route.points.first() == g.at(0.0, 0.0) && f.route.points.last() == g.at(2000.0, 0.0))
    }

    /** An engine that lists a slower alternate first (as Valhalla can: it orders by cost, not time). */
    private class SlowFirst(val inner: GridEngine) : dev.nullsect0r.blindspot.core.avoid.RoutingEngine by inner {
        override fun route(req: dev.nullsect0r.blindspot.core.avoid.RouteRequest) = inner.route(req)?.let { rs -> if (rs.size > 1) rs.sortedByDescending { it.durationS } else rs }
    }

    @Test fun fastestIsTheQuickestEvenWhenTheEngineListsAnotherFirst() {
        val g = ladder()
        val plan = AvoidancePlanner(SlowFirst(g), CameraIndex(emptyList(), ZoneSettings())).plan(listOf(g.at(0.0, 0.0), g.at(2000.0, 0.0)))
        val fastest = plan.option(OptionKind.FASTEST)!!
        assertTrue(plan.options.all { it.route.durationS >= fastest.route.durationS }, "no option is quicker than Fastest")
        assertEquals(2000.0, fastest.route.distanceM, 1.0)
    }

    @Test fun noCamerasMeansOneOption() {
        val g = ladder()
        val plan = AvoidancePlanner(g, CameraIndex(emptyList(), ZoneSettings())).plan(listOf(g.at(0.0, 0.0), g.at(2000.0, 0.0)))
        assertEquals(listOf(OptionKind.FASTEST), plan.options.map { it.kind })
        assertNull(plan.fewestOverBudgetS)
    }

    @Test fun optimiseOrderVisitsInLine() {
        val g = ladder()
        val p = AvoidancePlanner(g, CameraIndex(emptyList(), ZoneSettings()))
        val stops = listOf(g.at(0.0, 0.0), g.at(1500.0, 0.0), g.at(500.0, 0.0), g.at(1000.0, 0.0), g.at(2000.0, 0.0))
        assertEquals(listOf(stops[0], stops[2], stops[3], stops[1], stops[4]), p.optimiseOrder(stops))
    }
}
