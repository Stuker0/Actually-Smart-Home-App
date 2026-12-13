package com.actuallysmarthome.lights.schedule

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/** Sunrise and sunset from latitude/longitude, computed offline (NOAA almanac method). */
object Sun {
    private const val ZENITH = 90.833 // official sunrise/sunset, includes refraction

    /**
     * The moment of sunrise or sunset on [date] (a day in [zone]), in epoch ms.
     * Null when the sun doesn't rise or set that day (polar day or night).
     */
    fun time(date: LocalDate, lat: Double, lon: Double, sunset: Boolean, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val n = date.dayOfYear
        val lngHour = lon / 15.0
        val t = n + ((if (sunset) 18.0 else 6.0) - lngHour) / 24.0
        val m = 0.9856 * t - 3.289
        val l = norm360(m + 1.916 * sinD(m) + 0.020 * sinD(2 * m) + 282.634)

        var ra = norm360(deg(atan(0.91764 * tanD(l))))
        ra += floor(l / 90.0) * 90.0 - floor(ra / 90.0) * 90.0
        ra /= 15.0

        val sinDec = 0.39782 * sinD(l)
        val cosDec = cos(asin(sinDec))
        val cosH = (cosD(ZENITH) - sinDec * sinD(lat)) / (cosDec * cosD(lat))
        if (cosH > 1 || cosH < -1) return null

        val h = (if (sunset) deg(acos(cosH)) else 360.0 - deg(acos(cosH))) / 15.0
        val localMeanTime = h + ra - 0.06571 * t - 6.622
        val utHours = ((localMeanTime - lngHour) % 24.0 + 24.0) % 24.0

        // The UTC result can land on the previous or next UTC day; pick the one that
        // falls in the right part of the local day.
        val utcMidnight = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val candidate = utcMidnight + (utHours * 3_600_000).toLong()
        val target = date.atTime(if (sunset) 18 else 6, 0).atZone(zone).toInstant().toEpochMilli()
        return listOf(candidate - DAY, candidate, candidate + DAY).minBy { abs(it - target) }
    }

    private const val DAY = 86_400_000L
    private fun deg(rad: Double) = Math.toDegrees(rad)
    private fun sinD(d: Double) = sin(Math.toRadians(d))
    private fun cosD(d: Double) = cos(Math.toRadians(d))
    private fun tanD(d: Double) = tan(Math.toRadians(d))
    private fun norm360(d: Double) = ((d % 360.0) + 360.0) % 360.0
}
