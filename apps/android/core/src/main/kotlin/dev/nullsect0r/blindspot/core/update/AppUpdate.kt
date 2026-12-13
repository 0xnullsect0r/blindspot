package dev.nullsect0r.blindspot.core.update

/** Release helpers for the GitHub self-updater (Lapboard's docs/spec/updates.md contract). */
object AppUpdate {
    /** vX.Y.Z → X·10000 + Y·100 + Z; null for anything else (suffixes like -rc1 are ignored). */
    fun versionCode(tag: String): Int? {
        val m = Regex("""^v?(\d+)\.(\d+)\.(\d+)$""").find(tag.trim()) ?: return null
        val (a, b, c) = m.destructured
        return a.toInt() * 10000 + b.toInt() * 100 + c.toInt()
    }

    /** Local builds (versionCode 1) never offer updates. */
    fun isNewer(tag: String, installed: Int): Boolean {
        if (installed <= 1) return false
        return (versionCode(tag) ?: return false) > installed
    }

    fun pickApk(tag: String, names: List<String>): String? {
        val v = tag.removePrefix("v")
        return names.firstOrNull { it == "Blindspot-$v.apk" } ?: names.filter { it.endsWith(".apk") }.singleOrNull()
    }

    /** The hash for [file] in a SHA256SUMS text (`<hex>  <name>` per line). */
    fun sha256For(sums: String, file: String): String? = sums.lineSequence()
        .map { it.trim().split(Regex("""\s+\*?"""), limit = 2) }
        .firstOrNull { it.size == 2 && it[1].trim() == file }?.get(0)?.lowercase()
}
