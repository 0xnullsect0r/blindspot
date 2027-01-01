package dev.nullsect0r.blindspot.core.search

/** "Franklin, North Carolina", "Franklin, NC", "Salem Oregon": a place name and the US state it is in. */
data class CityState(val place: String, val state: String, val code: String) {
    /** The pack for this state: its id ("north-carolina") or name ("North Carolina"). */
    fun matchesPack(region: String, name: String) = name.equals(state, ignoreCase = true) || region.equals(state.lowercase().replace(' ', '-'), ignoreCase = true)
}

object PlaceQuery {
    val STATES = mapOf(
        "AL" to "Alabama", "AK" to "Alaska", "AZ" to "Arizona", "AR" to "Arkansas", "CA" to "California", "CO" to "Colorado",
        "CT" to "Connecticut", "DE" to "Delaware", "DC" to "District of Columbia", "FL" to "Florida", "GA" to "Georgia", "HI" to "Hawaii",
        "ID" to "Idaho", "IL" to "Illinois", "IN" to "Indiana", "IA" to "Iowa", "KS" to "Kansas", "KY" to "Kentucky", "LA" to "Louisiana",
        "ME" to "Maine", "MD" to "Maryland", "MA" to "Massachusetts", "MI" to "Michigan", "MN" to "Minnesota", "MS" to "Mississippi",
        "MO" to "Missouri", "MT" to "Montana", "NE" to "Nebraska", "NV" to "Nevada", "NH" to "New Hampshire", "NJ" to "New Jersey",
        "NM" to "New Mexico", "NY" to "New York", "NC" to "North Carolina", "ND" to "North Dakota", "OH" to "Ohio", "OK" to "Oklahoma",
        "OR" to "Oregon", "PA" to "Pennsylvania", "RI" to "Rhode Island", "SC" to "South Carolina", "SD" to "South Dakota",
        "TN" to "Tennessee", "TX" to "Texas", "UT" to "Utah", "VT" to "Vermont", "VA" to "Virginia", "WA" to "Washington",
        "WV" to "West Virginia", "WI" to "Wisconsin", "WY" to "Wyoming",
    )
    private val BY_NAME = STATES.entries.associate { (c, n) -> n.lowercase() to c }

    /**
     * A trailing state after a comma ("Franklin, NC", "Franklin, North Carolina", "Portland, Maine, USA"), or a
     * trailing full state name without one ("Salem Oregon"). Two-letter codes need the comma: "Main St NE" is a
     * street, not Nebraska. Null when there's no state, or nothing before it.
     */
    fun cityState(query: String): CityState? {
        val q = query.trim().removeSuffix(".").replace(Regex(""",\s*(usa|us|united states)$""", RegexOption.IGNORE_CASE), "").trim()
        val comma = q.lastIndexOf(',')
        if (comma > 0) {
            val place = q.substring(0, comma).trim().trimEnd(',')
            val tail = q.substring(comma + 1).trim().lowercase().replace(".", "")
            val code = BY_NAME[tail] ?: tail.uppercase().takeIf { it.length == 2 && it in STATES }
            if (code != null && place.isNotEmpty()) return CityState(place, STATES.getValue(code), code)
            return null
        }
        val lower = q.lowercase()
        // Longest name first, so "West Virginia" isn't read as Virginia.
        for ((name, code) in BY_NAME.entries.sortedByDescending { it.key.length }) {
            if (lower.endsWith(" $name")) {
                val place = q.dropLast(name.length).trim()
                if (place.isNotEmpty()) return CityState(place, STATES.getValue(code), code)
            }
        }
        return null
    }

    /** Settlement kinds, most important first: a "City, State" query resolves to these before streets and POIs. */
    val SETTLEMENTS = listOf("city", "town", "village", "suburb", "hamlet")

    /**
     * Orders candidate places for "City, State": in the state first, exact name before partial, then by importance
     * (the pack's rank: a town of 4,000 above a hamlet of the same name).
     */
    fun <T> order(cands: List<T>, name: (T) -> String, rank: (T) -> Int, inState: (T) -> Boolean, place: String): List<T> {
        val p = PoiSearch.norm(place)
        return cands.sortedWith(compareBy<T>({ if (inState(it)) 0 else 1 }, { if (PoiSearch.norm(name(it)) == p) 0 else 1 }, { -rank(it) }))
    }
}
