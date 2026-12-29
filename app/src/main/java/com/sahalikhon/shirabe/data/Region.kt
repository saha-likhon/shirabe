package com.sahalikhon.shirabe.data

import android.content.Context
import android.telephony.TelephonyManager
import java.util.Locale
import java.util.TimeZone

/**
 * Country detection. Order: Settings override, SIM country,
 * network country, timezone country, locale country, else "ZZ"
 * (unknown). Locale is LAST on purpose: many phones ship an
 * en_GB locale, which wrongly reported Bangladeshi users as
 * United Kingdom in stats and suggestions. Never default to
 * GB/US. Used for InnerTube `gl` and anonymous-stats country.
 */
object Region {

    /** Live override from Settings ("" = auto). Set by the
     *  ViewModel prefs collector, like DohDns.provider. */
    @Volatile var override: String = ""

    private val TIMEZONE_COUNTRY = mapOf(
        "Asia/Dhaka" to "BD",
        "Asia/Kolkata" to "IN", "Asia/Calcutta" to "IN",
        "Asia/Karachi" to "PK",
        "Asia/Kathmandu" to "NP", "Asia/Katmandu" to "NP",
        "Asia/Colombo" to "LK",
        "Asia/Thimphu" to "BT",
        "Asia/Yangon" to "MM", "Asia/Rangoon" to "MM",
        "Asia/Bangkok" to "TH",
        "Asia/Jakarta" to "ID",
        "Asia/Kuala_Lumpur" to "MY",
        "Asia/Singapore" to "SG",
        "Asia/Manila" to "PH",
        "Asia/Ho_Chi_Minh" to "VN",
        "Asia/Tokyo" to "JP",
        "Asia/Seoul" to "KR",
        "Asia/Shanghai" to "CN",
        "Asia/Hong_Kong" to "HK",
        "Asia/Taipei" to "TW",
        "Asia/Dubai" to "AE",
        "Asia/Riyadh" to "SA",
        "Asia/Qatar" to "QA",
        "Asia/Kuwait" to "KW",
        "Europe/London" to "GB",
        "Europe/Dublin" to "IE",
        "Europe/Paris" to "FR",
        "Europe/Berlin" to "DE",
        "Europe/Madrid" to "ES",
        "Europe/Rome" to "IT",
        "Europe/Amsterdam" to "NL",
        "Europe/Istanbul" to "TR",
        "Europe/Moscow" to "RU",
        "America/New_York" to "US",
        "America/Chicago" to "US",
        "America/Denver" to "US",
        "America/Los_Angeles" to "US",
        "America/Toronto" to "CA",
        "America/Vancouver" to "CA",
        "America/Mexico_City" to "MX",
        "America/Sao_Paulo" to "BR",
        "Australia/Sydney" to "AU",
        "Australia/Melbourne" to "AU",
        "Pacific/Auckland" to "NZ",
        "Africa/Cairo" to "EG",
        "Africa/Lagos" to "NG",
        "Africa/Johannesburg" to "ZA",
    )

    private fun valid(code: String?): String? {
        val c = code?.trim()?.uppercase(Locale.US) ?: return null
        return if (c.length == 2 && c.all { it.isLetter() }) c else null
    }

    /** Pure detection, unit-testable. Timezone beats locale. */
    fun detect(
        overrideCode: String,
        localeCountry: String?,
        timezoneId: String?,
        simCountry: String? = null,
        networkCountry: String? = null,
    ): String =
        valid(overrideCode)
            ?: valid(simCountry)
            ?: valid(networkCountry)
            ?: timezoneId?.let { TIMEZONE_COUNTRY[it] }
            ?: valid(localeCountry)
            ?: "ZZ"

    fun current(context: Context? = null): String {
        val telephony = context?.let {
            runCatching {
                it.getSystemService(TelephonyManager::class.java)
            }.getOrNull()
        }
        return detect(
            overrideCode = override,
            localeCountry = runCatching { Locale.getDefault().country }
                .getOrNull(),
            timezoneId = runCatching { TimeZone.getDefault().id }
                .getOrNull(),
            simCountry = telephony?.let {
                runCatching { it.simCountryIso }.getOrNull()
            },
            networkCountry = telephony?.let {
                runCatching { it.networkCountryIso }.getOrNull()
            },
        )
    }

    fun displayName(code: String): String =
        runCatching {
            Locale.forLanguageTag("und-$code")
                .getDisplayCountry(Locale.ENGLISH)
        }.getOrDefault(code).ifBlank { code }

    /**
     * Curated Home shelves (title to search query) per region.
     * BD gets Saha's exact set; neighbours get their local mix;
     * everywhere else gets local popular + English trending.
     */
    fun curatedQueries(code: String, year: Int): List<Pair<String, String>> =
        when (code) {
            "BD" -> listOf(
                "Bangladeshi Band" to "Bangladeshi band songs popular",
                "Hindi Hits" to "Hindi hits $year popular songs",
                "Bengali Songs" to "Bengali songs popular hits",
                "Bollywood" to "Bollywood hits $year songs",
                "English Trending" to "English trending songs $year",
            )
            "IN" -> listOf(
                "Bollywood" to "Bollywood hits $year songs",
                "Hindi Hits" to "Hindi hits $year popular songs",
                "Punjabi Hits" to "Punjabi hits $year songs",
                "Bengali Songs" to "Bengali songs popular hits",
                "English Trending" to "English trending songs $year",
            )
            "PK" -> listOf(
                "Pakistani Hits" to "Pakistani songs popular hits $year",
                "Urdu Songs" to "Urdu songs popular",
                "Bollywood" to "Bollywood hits $year songs",
                "Hindi Hits" to "Hindi hits $year popular songs",
                "English Trending" to "English trending songs $year",
            )
            "NP" -> listOf(
                "Nepali Hits" to "Nepali songs popular hits $year",
                "Hindi Hits" to "Hindi hits $year popular songs",
                "Bollywood" to "Bollywood hits $year songs",
                "English Trending" to "English trending songs $year",
            )
            "LK" -> listOf(
                "Sinhala Hits" to "Sinhala songs popular hits $year",
                "Tamil Hits" to "Tamil hits $year songs",
                "Hindi Hits" to "Hindi hits $year popular songs",
                "English Trending" to "English trending songs $year",
            )
            else -> {
                val country = displayName(code)
                listOf(
                    "Popular in $country" to
                        "$country popular songs $year",
                    "Trending in $country" to
                        "$country trending songs $year",
                    "English Trending" to
                        "English trending songs $year",
                    "Global Hits" to "global top hits $year songs",
                )
            }
        }
}
