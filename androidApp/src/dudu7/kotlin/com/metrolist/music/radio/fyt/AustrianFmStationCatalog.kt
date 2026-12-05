package com.metrolist.music.radio.fyt

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

internal data class AustrianFmIdentity(val canonicalName: String, val radioAtSlug: String)

/** Curated, deterministic identities for common Austrian FM RDS names. */
internal object AustrianFmStationCatalog {
    private val antennaSteiermarkFrequencies =
        setOf(106.8f, 90.6f, 95.5f, 105.7f, 99.7f, 105.0f, 101.2f, 99.1f, 97.4f, 100.1f, 103.4f, 104.2f, 88.9f, 96.8f, 106.5f, 106.1f, 104.4f, 92.0f, 100.7f, 97.0f)
    private val antennaKaerntenFrequencies =
        setOf(96.1f, 101.1f, 95.7f, 104.9f, 107.4f, 102.1f, 104.3f)

    private val oe1 = AustrianFmIdentity("Ö1", "oe1")
    private val oe3 = AustrianFmIdentity("Hitradio Ö3", "oe3")
    private val fm4 = AustrianFmIdentity("FM4", "fm4")
    private val radioSteiermark = AustrianFmIdentity("ORF Radio Steiermark", "steiermark")
    private val oe24 = AustrianFmIdentity("oe24 RADIO", "oe24")
    private val njoy = AustrianFmIdentity("NJOY Radio | 88.2 fm Steiermark", "njoyaustria")
    private val antennaSteiermark = AustrianFmIdentity("Antenne Steiermark", "antennesteiermark")
    private val antennaKaernten = AustrianFmIdentity("Antenne Kärnten", "antennekaernten")

    fun identify(stationName: String, frequencies: List<Float>): AustrianFmIdentity? {
        val compact = normalizeAlias(stationName).replace(" ", "")
        return when {
            compact in setOf("oe1", "orfoe1", "orfradiooe1") -> oe1
            compact in setOf("oe3", "orfoe3", "orfradiooe3", "hitradiooe3") -> oe3
            compact in setOf("fm4", "orffm4", "orfradiofm4") -> fm4
            compact in setOf("oe24", "oe24radio", "radiooe24") -> oe24
            compact in setOf("radiosteiermark", "orfradiosteiermark", "orfsteiermark", "radiostmk") -> radioSteiermark
            compact == "radiost" && hasFrequency(frequencies, 98.7f) -> radioSteiermark
            compact in setOf("njoy", "njoyradio", "njoy882", "njoyradio882fmsteiermark") && hasFrequency(frequencies, 88.2f) -> njoy
            compact.contains("antennesteiermark") || compact in setOf("antennestmk", "antstmk") -> antennaSteiermark
            compact.contains("antennekaernten") || compact in setOf("antennektn", "antktn") -> antennaKaernten
            compact == "antenne" -> identifyAntenneByFrequency(frequencies)
            else -> null
        }
    }

    private fun identifyAntenneByFrequency(frequencies: List<Float>): AustrianFmIdentity? {
        val steiermark = antennaSteiermarkFrequencies.any { known -> hasFrequency(frequencies, known) }
        val kaernten = antennaKaerntenFrequencies.any { known -> hasFrequency(frequencies, known) }
        return when {
            steiermark && !kaernten -> antennaSteiermark
            kaernten && !steiermark -> antennaKaernten
            else -> null
        }
    }

    private fun hasFrequency(values: List<Float>, expected: Float): Boolean =
        values.any { abs(it - expected) < 0.06f }
}

internal fun normalizeAlias(value: String): String {
    val transliterated =
        value.lowercase(Locale.GERMAN)
            .replace("ä", "ae")
            .replace("ö", "oe")
            .replace("ü", "ue")
            .replace("ß", "ss")
    return Normalizer.normalize(transliterated, Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace("&", " und ")
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()
}
