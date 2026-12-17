package dev.nullsect0r.blindspot.core.geo

/**
 * A static, STR-packed R-tree over bounding boxes. Built once per camera set (tens of thousands
 * of zones in a few ms) and queried along routes.
 */
class RTree<T>(items: List<Pair<BBox, T>>, private val fanout: Int = 16) {
    private class Node<T>(val box: BBox, val children: List<Node<T>>?, val item: T?)

    private val root: Node<T>?
    val size = items.size

    init {
        var level: List<Node<T>> = items.map { Node(it.first, null, it.second) }
        if (level.isEmpty()) {
            root = null
        } else {
            while (level.size > 1) level = pack(level)
            root = level[0]
        }
    }

    private fun pack(nodes: List<Node<T>>): List<Node<T>> {
        val leaves = Math.ceil(nodes.size / fanout.toDouble()).toInt()
        val slices = Math.ceil(Math.sqrt(leaves.toDouble())).toInt()
        val perSlice = slices * fanout
        val out = ArrayList<Node<T>>()
        nodes.sortedBy { (it.box.west + it.box.east) / 2 }.chunked(perSlice).forEach { slice ->
            slice.sortedBy { (it.box.south + it.box.north) / 2 }.chunked(fanout).forEach { group ->
                out += Node(group.map { it.box }.reduce(BBox::union), group, null)
            }
        }
        return out
    }

    fun query(box: BBox, out: MutableCollection<T> = ArrayList()): MutableCollection<T> {
        val r = root ?: return out
        val stack = ArrayDeque<Node<T>>()
        stack.add(r)
        while (stack.isNotEmpty()) {
            val n = stack.removeLast()
            if (!n.box.intersects(box)) continue
            if (n.children == null) out.add(n.item as T) else stack.addAll(n.children)
        }
        return out
    }
}
