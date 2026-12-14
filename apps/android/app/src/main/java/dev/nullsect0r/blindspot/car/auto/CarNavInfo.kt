package dev.nullsect0r.blindspot.car.auto

import androidx.car.app.model.CarText
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.RoutingInfo
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import dev.nullsect0r.blindspot.core.nav.NavProgress
import dev.nullsect0r.blindspot.data.Units
import java.util.TimeZone
import dev.nullsect0r.blindspot.core.avoid.Step as RouteStep

/** Navigation state in the car's terms: the turn card (RoutingInfo) and the trip the car shows on its cluster/HUD. */
object CarNavInfo {
    fun distance(m: Double, units: Units): Distance = if (units == Units.METRIC) {
        when {
            m < 1000 -> Distance.create((Math.round(m / 10) * 10).toDouble(), Distance.UNIT_METERS)
            m < 10_000 -> Distance.create(m / 1000, Distance.UNIT_KILOMETERS_P1)
            else -> Distance.create(m / 1000, Distance.UNIT_KILOMETERS)
        }
    } else {
        val ft = m * 3.28084
        val mi = m / 1609.344
        when {
            ft < 1000 -> Distance.create((Math.round(ft / 50) * 50).toDouble(), Distance.UNIT_FEET)
            mi < 10 -> Distance.create(mi, Distance.UNIT_MILES_P1)
            else -> Distance.create(mi, Distance.UNIT_MILES)
        }
    }

    /** The maneuver you do next: [next] carries its type; [instruction] is the banner of the step you're on. */
    fun step(maneuverStep: RouteStep, instruction: String?): Step {
        val b = Step.Builder(CarText.create(instruction ?: maneuverStep.instruction))
            .setManeuver(CarManeuvers.maneuver(maneuverStep))
        val road = listOfNotNull(maneuverStep.ref, maneuverStep.name).joinToString(" · ").ifBlank { null }
        road?.let { b.setRoad(it) }
        val lanes = CarManeuvers.lanes(maneuverStep.lanes)
        if (lanes.isNotEmpty()) {
            lanes.forEach { b.addLane(it) }
            // The car draws the lanes itself when it can; this image is the fallback.
            b.setLanesImage(LaneImage.of(maneuverStep.lanes))
        }
        return b.build()
    }

    fun routingInfo(p: NavProgress, units: Units): RoutingInfo {
        val upcoming = p.next ?: p.step
        val b = RoutingInfo.Builder().setCurrentStep(step(upcoming, p.step.banner), distance(p.toManeuverM, units))
        p.afterNext?.let { b.setNextStep(step(it, p.next?.banner)) }
        return b.build()
    }

    fun estimate(remainingM: Double, remainingS: Double, units: Units): TravelEstimate {
        val arrive = System.currentTimeMillis() + (remainingS * 1000).toLong()
        return TravelEstimate.Builder(distance(remainingM, units), DateTimeWithZone.create(arrive, TimeZone.getDefault()))
            .setRemainingTimeSeconds(remainingS.toLong().coerceAtLeast(0)).build()
    }

    fun trip(p: NavProgress, destName: String?, units: Units, loading: Boolean): Trip {
        val b = Trip.Builder().setLoading(loading)
        if (!loading) {
            val upcoming = p.next ?: p.step
            b.addStep(step(upcoming, p.step.banner), estimate(p.toManeuverM, p.toManeuverM / (p.remainingM.coerceAtLeast(1.0)) * p.remainingS, units))
            b.addDestination(Destination.Builder().setName(destName ?: "Destination").build(), estimate(p.remainingM, p.remainingS, units))
            listOfNotNull(upcoming.ref, upcoming.name).joinToString(" · ").ifBlank { null }?.let { b.setCurrentRoad(it) }
        }
        return b.build()
    }
}
