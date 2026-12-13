package com.actuallysmarthome.lights.schedule

import com.actuallysmarthome.lights.core.Env
import java.text.Normalizer

data class City(val name: String, val region: String, val country: String, val lat: Double, val lon: Double) {
    val label: String get() = listOf(name, region.takeIf { it.isNotEmpty() && it != name }, country).filterNotNull().joinToString(", ")
}

/**
 * The place used for sunrise/sunset. Chosen by hand from an offline list of cities:
 * the app never asks for or detects your location.
 */
object Places {
    @Volatile private var cities: List<Pair<String, City>>? = null // (search key, city), biggest first

    private fun load(): List<Pair<String, City>> = cities ?: synchronized(this) {
        cities ?: Env.platform.openCities().bufferedReader().useLines { lines ->
            lines.filter { !it.startsWith("#") }.mapNotNull { line ->
                val p = line.split('\t')
                if (p.size < 6) return@mapNotNull null
                val city = City(p[0], p[2], p[3], p[4].toDouble(), p[5].toDouble())
                fold(p[0] + " " + p[1]) to city
            }.toList()
        }.also { cities = it }
    }

    /** Cities whose name starts with (then contains) [query], ignoring accents and case. */
    fun search(query: String, limit: Int = 30): List<City> {
        val q = fold(query.trim())
        if (q.length < 2) return emptyList()
        val all = load()
        val starts = all.asSequence().filter { (key, _) -> key.startsWith(q) || key.contains(" $q") }
        val contains = all.asSequence().filter { (key, _) -> key.contains(q) }
        return (starts + contains).map { it.second }.distinct().take(limit).toList()
    }

    fun saved(): City? {
        val p = prefs()
        val lat = p.get("lat")?.toDoubleOrNull() ?: return null
        val lon = p.get("lon")?.toDoubleOrNull() ?: return null
        return City(p.get("name").orEmpty(), p.get("region").orEmpty(), p.get("country").orEmpty(), lat, lon)
    }

    fun save(city: City) {
        prefs().edit(
            mapOf(
                "name" to city.name, "region" to city.region, "country" to city.country,
                "lat" to city.lat.toString(), "lon" to city.lon.toString(),
            ),
        )
    }

    private fun prefs() = Env.platform.settings("place")

    private fun fold(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
}
