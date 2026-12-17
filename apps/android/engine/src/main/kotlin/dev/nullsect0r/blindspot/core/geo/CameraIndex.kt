package dev.nullsect0r.blindspot.core.geo

import dev.nullsect0r.blindspot.core.model.Camera
import dev.nullsect0r.blindspot.core.model.ZoneSettings

/** Where a route meets a camera zone: the camera, the first shape segment that touches it, and the closest distance. */
data class CameraHit(val camera: Camera, val segmentIndex: Int, val distanceM: Double, val alongM: Double)

/** Every camera's zones for one [ZoneSettings], indexed for fast route checks. */
class CameraIndex(val cameras: List<Camera>, val settings: ZoneSettings) {
    val zones: List<Zone> = cameras.flatMap { Zones.forCamera(it, settings) }
    private val tree = RTree(zones.map { it.bbox to it })
    private val camTree = RTree(cameras.map { BBox(it.lon, it.lat, it.lon, it.lat) to it })

    fun zonesOf(cam: Camera): List<Zone> = zones.filter { it.camera.id == cam.id }

    fun zonesIn(box: BBox): Collection<Zone> = tree.query(box, LinkedHashSet())

    fun camerasIn(box: BBox): Collection<Camera> = camTree.query(box)

    fun camerasNear(p: LatLon, radiusM: Double): List<Camera> =
        camTree.query(BBox(p.lon, p.lat, p.lon, p.lat).expand(radiusM)).filter { Geo.distance(p, it.pos) <= radiusM }

    /** Cameras whose zone contains [p] (e.g. a start or destination inside a zone). */
    fun zonesContaining(p: LatLon): List<Zone> = zonesIn(BBox(p.lon, p.lat, p.lon, p.lat)).filter { it.contains(p) }

    /** Cameras whose zones the polyline crosses, in route order, one hit per camera. */
    fun hits(points: List<LatLon>): List<CameraHit> {
        val seen = HashMap<String, CameraHit>()
        var along = 0.0
        for (i in 0 until points.size - 1) {
            val a = points[i]; val b = points[i + 1]
            val segLen = Geo.distance(a, b)
            val box = BBox.of(listOf(a, b))
            for (z in tree.query(box, ArrayList())) {
                val id = z.camera.id
                if (id in seen) continue
                if (z.intersectsSegment(a, b)) {
                    val f = LocalFrame(z.camera.pos)
                    val (d, t) = Planar.pointSegDistance(0.0, 0.0, f.x(a), f.y(a), f.x(b), f.y(b))
                    seen[id] = CameraHit(z.camera, i, d, along + t * segLen)
                }
            }
            along += segLen
        }
        return seen.values.sortedBy { it.alongM }
    }
}
