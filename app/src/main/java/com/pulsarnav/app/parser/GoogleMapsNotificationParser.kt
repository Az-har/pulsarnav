package com.pulsarnav.app.parser

import com.pulsarnav.app.model.Maneuver
import com.pulsarnav.app.protocol.OtcPacketBuilder
import java.util.Calendar
import java.util.regex.Pattern

data class ParsedNavigationStep(
    val maneuver: Maneuver,
    val distanceMeters: Int,
    val totalDistanceMeters: Int,
    val streetName: String,
    val rawDistanceText: String,
    val etaHour: Int,
    val etaMinute: Int,
    val etaIsAm: Boolean,
    val roundaboutExit: Int = 0
)

object GoogleMapsNotificationParser {

    private val DIST_REGEX = Pattern.compile("(?i)(\\d{1,3}(?:,\\d{3})+(?:\\.\\d+)?|\\d+(?:[.,]\\d+)?)\\s*(km|mi|ft|yd|m)\\b")
    private val CLOCK_REGEX = Pattern.compile("(\\d{1,2}):(\\d{2})(?:\\s*([ap]m))?", Pattern.CASE_INSENSITIVE)
    private val ETA_MIN_REGEX = Pattern.compile("(\\d+)\\s*min", Pattern.CASE_INSENSITIVE)
    private val ETA_HR_REGEX = Pattern.compile("(\\d+)\\s*(?:hr|hour)", Pattern.CASE_INSENSITIVE)
    private val STREET_META_ONLY_REGEX = Regex("(?i)^(?:\\d+(?:[.,]\\d+)?\\s*(?:km|mi|ft|yd|m|min|hr|hours?)|\\d{1,2}:\\d{2}\\s*(?:[ap]m)?|[\\s·•|,()\\-])+$")
    private val ROUNDABOUT_LEFT_REGEX = Regex("(?i)\\b(?:turn\\s+left|keep\\s+left|bear\\s+left|exit\\s+left|left)\\b")
    private val COMMA_THOUSANDS_REGEX = Regex("\\d{1,3}(,\\d{3})+(?:\\.\\d+)?")
    private val TURN_PREFIX_REGEX = Regex("(?i)^(?:head (?:north|south|east|west|toward)|turn (?:left|right|sharp left|sharp right|slight left|slight right)|take a (?:left|right)|keep (?:left|right)|continue (?:onto|on|straight)?)\\s+(?:on|onto|toward|at)?\\s*")
    private val STREET_CLEAN_REGEX = Regex("[^0-9a-zA-Z. ]")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private const val MAX_STREET_LEN = 31

    fun parse(
        title: String?,
        text: String?,
        subtext: String?,
        primaryInfo: String? = null,
        secondaryInfo: String? = null,
        progressMax: Int = -1,
        iconObj: Any? = null
    ): ParsedNavigationStep? {
        val sTitle = title?.trim().orEmpty()
        val sText = text?.trim().orEmpty()
        val sSubtext = subtext?.trim().orEmpty()
        val sPrimaryInfo = primaryInfo?.trim().orEmpty()
        val sSecondaryInfo = secondaryInfo?.trim().orEmpty()

        if (sTitle.isBlank() && sText.isBlank() && sSubtext.isBlank() && sPrimaryInfo.isBlank() && sSecondaryInfo.isBlank()) {
            return null
        }
        if (sTitle.isEmpty() && sSubtext.isEmpty() && sText.contains("rerout", ignoreCase = true)) {
            return null // Rerouting
        }

        // 1. Step Distance (check ongoing activity primaryInfo first, then title, then text)
        var parsedStepDist = parseDistanceMeters(sPrimaryInfo)
        if (parsedStepDist < 0) {
            parsedStepDist = parseDistanceMeters(sTitle)
        }
        if (parsedStepDist < 0) {
            parsedStepDist = parseDistanceMeters(sText)
        }
        val stepDist = parsedStepDist.coerceAtLeast(0)

        // 2. Total Trip Distance (prioritize subtext/secondaryInfo over misleading progressMax)
        var totalDist = parseDistanceMeters(sSubtext)
        if (totalDist < 0) {
            totalDist = parseDistanceMeters(sSecondaryInfo)
        }
        if (totalDist < 0 && progressMax > 1000) {
            totalDist = progressMax
        }
        if (totalDist < 0) {
            totalDist = stepDist
        }

        // 3. Maneuver Classification & Roundabout Exit Detection
        // Prefer primary instruction/title first so road names in secondary fields do not spoof directions.
        val headerContent = listOf(sPrimaryInfo, sTitle).filter { it.isNotBlank() }.joinToString(" ").lowercase()
        val instructionContent = listOf(sPrimaryInfo, sTitle, sText).filter { it.isNotBlank() }.joinToString(" ").lowercase()
        val textResult = classifyFromText(headerContent, parsedStepDist)
            ?: classifyFromText(sText.lowercase(), parsedStepDist)
            ?: classifyFromText(instructionContent, parsedStepDist)
        var classifiedManeuver = textResult?.maneuver
        var roundaboutExit = textResult?.roundaboutExit ?: 0
        if (roundaboutExit == 0 && (classifiedManeuver == Maneuver.ROUNDABOUT_LEFT || classifiedManeuver == Maneuver.ROUNDABOUT_RIGHT)) {
            roundaboutExit = parseRoundaboutExit(instructionContent)
        }

        if (iconObj != null && (classifiedManeuver == null ||
                    classifiedManeuver == Maneuver.ROUNDABOUT_LEFT ||
                    classifiedManeuver == Maneuver.ROUNDABOUT_RIGHT)
        ) {
            val match = ManeuverMatcher.match(iconObj)
            if (match != null && match.score >= 0.60) {
                if (classifiedManeuver == null) {
                    classifiedManeuver = match.maneuver
                    if (classifiedManeuver == Maneuver.ROUNDABOUT_LEFT || classifiedManeuver == Maneuver.ROUNDABOUT_RIGHT) {
                        roundaboutExit = parseRoundaboutExit(instructionContent)
                    }
                } else if ((match.maneuver == Maneuver.ROUNDABOUT_LEFT || match.maneuver == Maneuver.ROUNDABOUT_RIGHT) &&
                    !ROUNDABOUT_LEFT_REGEX.containsMatchIn(instructionContent) &&
                    !instructionContent.contains("right")
                ) {
                    classifiedManeuver = match.maneuver
                }
            }
        }
        val finalManeuver = classifiedManeuver ?: Maneuver.STRAIGHT

        // 4. Street / Road Name (avoid ETA-only secondaryInfo replacing road name)
        val cleanStreet = if (sSecondaryInfo.isNotBlank() && !STREET_META_ONLY_REGEX.matches(sSecondaryInfo)) {
            cleanStreetName(sSecondaryInfo, "")
        } else {
            cleanStreetName(sText, sTitle)
        }

        // 5. ETA Time / Clock
        val etaSources = listOf(sSubtext, sSecondaryInfo, sText)
        val clock = etaSources.firstNotNullOfOrNull { parseEtaClock(it) }
        val etaHour: Int
        val etaMinute: Int
        val etaIsAm: Boolean

        if (clock != null) {
            etaHour = clock.hour
            etaMinute = clock.minute
            etaIsAm = clock.isAm
        } else {
            val cal = Calendar.getInstance()
            val totalSeconds = etaSources.firstOrNull { parseEtaSeconds(it) > 0 }?.let { parseEtaSeconds(it) } ?: -1
            if (totalSeconds > 0) {
                cal.add(Calendar.SECOND, totalSeconds)
            }
            etaIsAm = (cal.get(Calendar.AM_PM) == Calendar.AM)
            var h = cal.get(Calendar.HOUR)
            if (h == 0) h = 12
            etaHour = h
            etaMinute = cal.get(Calendar.MINUTE)
        }

        val rawDist = when {
            sPrimaryInfo.isNotBlank() && parseDistanceMeters(sPrimaryInfo) >= 0 -> sPrimaryInfo
            DIST_REGEX.matcher(sTitle).find() -> sTitle
            DIST_REGEX.matcher(sText).find() -> sText
            parsedStepDist >= 0 -> "${stepDist} m"
            else -> ""
        }

        return ParsedNavigationStep(
            maneuver = finalManeuver,
            distanceMeters = stepDist,
            totalDistanceMeters = totalDist,
            streetName = cleanStreet,
            rawDistanceText = rawDist,
            etaHour = etaHour,
            etaMinute = etaMinute,
            etaIsAm = etaIsAm,
            roundaboutExit = roundaboutExit
        )
    }

    private data class ManeuverResult(val maneuver: Maneuver, val roundaboutExit: Int = 0)

    private val ROUNDABOUT_EXIT_REGEX = Pattern.compile(
        "(?i)(?:take\\s+(?:the\\s+)?)?(\\d+)(?:st|nd|rd|th)?\\s+exit|(?:take\\s+)?exit\\s+(\\d+)|roundabout.*exit\\s*(\\d+)|leave.*roundabout.*(\\d+)",
        Pattern.CASE_INSENSITIVE
    )

    fun parseRoundaboutExit(text: String): Int {
        val s = text.lowercase()
        if (!s.contains("roundabout") && !s.contains("rotary")) return 0

        val m = ROUNDABOUT_EXIT_REGEX.matcher(s)
        if (m.find()) {
            val numStr = m.group(1) ?: m.group(2) ?: m.group(3) ?: (if (m.groupCount() >= 4) m.group(4) else null)
            val num = numStr?.toIntOrNull()
            if (num != null && num in 1..8) return num
        }

        return when {
            s.contains("1st exit") || s.contains("first exit") -> 1
            s.contains("2nd exit") || s.contains("second exit") -> 2
            s.contains("3rd exit") || s.contains("third exit") -> 3
            s.contains("4th exit") || s.contains("fourth exit") -> 4
            s.contains("5th exit") || s.contains("fifth exit") -> 5
            s.contains("6th exit") || s.contains("sixth exit") -> 6
            s.contains("7th exit") || s.contains("seventh exit") -> 7
            s.contains("8th exit") || s.contains("eighth exit") -> 8
            else -> 0 // Return 0 when exit is not explicitly stated — never assume or misguide the rider with Exit 1!
        }
    }

    private fun classifyFromText(s: String, distanceMeters: Int): ManeuverResult? {
        if (s.isEmpty()) return null

        // 1. Arrival detection: explicit arrival phrases OR non-turn arrival keywords when distance is genuinely 0..25m
        val isExplicitArrived = s.contains("you have arrived") ||
                s.contains("you've arrived") ||
                s.contains("arrived at destination") ||
                s.contains("welcome to your destination") ||
                s.contains("has arrived") ||
                s.contains("your destination is")

        val hasTurnKeyword = s.contains("turn left") || s.contains("turn right") ||
                s.contains("keep left") || s.contains("keep right") ||
                s.contains("slight") || s.contains("sharp") ||
                s.contains("fork") || s.contains("ramp") ||
                s.contains("roundabout") || s.contains("rotary") ||
                s.contains("u-turn") || s.contains("uturn")

        val isArrivalKeyword = s == "destination" || s.contains("your destination") ||
                s.contains("arrived") || s.contains("reached")

        if (isExplicitArrived || (isArrivalKeyword && !hasTurnKeyword && distanceMeters in 0..25)) {
            return ManeuverResult(Maneuver.DESTINATION_REACHED, 0)
        }

        // 2. Roundabout / Rotary with exit number extraction
        val isRoundabout = s.contains("roundabout") || s.contains("rotary") || s.contains("at the roundabout")
        if (isRoundabout) {
            val exit = parseRoundaboutExit(s)
            val m = if (ROUNDABOUT_LEFT_REGEX.containsMatchIn(s)) Maneuver.ROUNDABOUT_LEFT else Maneuver.ROUNDABOUT_RIGHT
            return ManeuverResult(m, exit)
        }

        val hasDirection = s.contains("turn left") || s.contains("turn right") ||
                s.contains("left onto") || s.contains("right onto") ||
                s.contains("keep left") || s.contains("keep right") ||
                s.contains("slight") || s.contains("sharp") ||
                s.contains("fork") || s.contains("merge") ||
                s.contains("u-turn") || s.contains("uturn") ||
                s.contains("ramp") || s.contains("head north") ||
                s.contains("head south") || s.contains("head east") ||
                s.contains("head west") || s.contains("head toward") ||
                s.contains("continue straight") || s.contains("continue onto") ||
                s.contains("stay on") ||
                // Waze patterns
                s.contains("exit left") || s.contains("exit right") ||
                s.contains("take the") ||
                s.contains("in left") || s.contains("in right")

        if (!hasDirection) return null

        val m = when {
            s.contains("u-turn") || s.contains("uturn") -> {
                if (s.contains("right")) Maneuver.U_TURN_RIGHT else Maneuver.U_TURN_LEFT
            }
            s.contains("sharp left") -> Maneuver.TURN_SHARP_LEFT
            s.contains("sharp right") -> Maneuver.TURN_SHARP_RIGHT
            s.contains("slight left") || s.contains("bear left") -> Maneuver.TURN_SLIGHT_LEFT
            s.contains("slight right") || s.contains("bear right") -> Maneuver.TURN_SLIGHT_RIGHT
            s.contains("keep left") -> Maneuver.KEEP_LEFT
            s.contains("keep right") -> Maneuver.KEEP_RIGHT
            s.contains("fork") && s.contains("left") -> Maneuver.FORK_LEFT
            s.contains("fork") && s.contains("right") -> Maneuver.FORK_RIGHT
            s.contains("exit left") || (s.contains("ramp") && s.contains("left")) -> Maneuver.RAMP_LEFT
            s.contains("exit right") || (s.contains("ramp") && s.contains("right")) -> Maneuver.RAMP_RIGHT
            s.contains("turn left") || s.contains("left onto") || s.contains("take a left") ||
                    s.contains("in left") -> Maneuver.TURN_LEFT
            s.contains("turn right") || s.contains("right onto") || s.contains("take a right") ||
                    s.contains("in right") -> Maneuver.TURN_RIGHT
            s.contains("head north") || s.contains("head south") || s.contains("head east") ||
                    s.contains("head west") || s.contains("head toward") ||
                    s.contains("continue straight") || s.contains("continue onto") ||
                    s.contains("stay on") -> Maneuver.STRAIGHT
            s.contains("merge") -> Maneuver.MERGE
            else -> null
        }

        if (m != null) {
            return ManeuverResult(m, 0)
        }

        if (s.contains("destination")) {
            val destManeuver = when {
                s.contains("right") -> Maneuver.TURN_SLIGHT_RIGHT
                s.contains("left") -> Maneuver.TURN_SLIGHT_LEFT
                else -> Maneuver.STRAIGHT
            }
            return ManeuverResult(destManeuver, 0)
        }

        return null
    }

    private fun parseDistanceMeters(s: String): Int {
        if (s.isEmpty()) return -1
        val m = DIST_REGEX.matcher(s)
        if (!m.find()) return -1

        val rawNum = m.group(1) ?: return -1
        val numStr = if (rawNum.matches(COMMA_THOUSANDS_REGEX)) {
            rawNum.replace(",", "")
        } else {
            rawNum.replace(',', '.')
        }
        val num = numStr.toDoubleOrNull() ?: return -1
        val unit = m.group(2)?.lowercase() ?: return -1

        return when (unit) {
            "m" -> num.toInt()
            "km" -> (num * 1000.0).toInt()
            "mi" -> (num * 1609.34).toInt()
            "ft" -> (num * 0.3048).toInt()
            "yd" -> (num * 0.9144).toInt()
            else -> -1
        }
    }

    private data class EtaClock(val hour: Int, val minute: Int, val isAm: Boolean)

    private fun parseEtaClock(s: String): EtaClock? {
        if (s.isEmpty()) return null
        val m = CLOCK_REGEX.matcher(s)
        if (!m.find()) return null

        var h = m.group(1)?.toIntOrNull() ?: return null
        val min = m.group(2)?.toIntOrNull() ?: return null
        val ampm = m.group(3)?.lowercase()

        val isAm = when (ampm) {
            "am" -> true
            "pm" -> false
            else -> {
                // 24-hour fallback
                val am = h < 12
                if (h == 0) h = 12
                else if (h > 12) h -= 12
                return EtaClock(h, min, am)
            }
        }
        if (h == 0) h = 12
        return EtaClock(h, min, isAm)
    }

    private fun parseEtaSeconds(s: String): Int {
        if (s.isEmpty()) return -1
        var sec = 0
        var found = false

        val mHr = ETA_HR_REGEX.matcher(s)
        if (mHr.find()) {
            val hr = mHr.group(1)?.toIntOrNull() ?: 0
            sec += hr * 3600
            found = true
        }

        val mMin = ETA_MIN_REGEX.matcher(s)
        if (mMin.find()) {
            val min = mMin.group(1)?.toIntOrNull() ?: 0
            sec += min * 60
            found = true
        }

        return if (found) sec else -1
    }

    private fun cleanStreetName(text: String, title: String): String {
        var s = text.trim()
        if (s.isBlank()) {
            s = title.trim()
            // Strip direction prefixes like "Head north on", "Turn left onto", "Keep right at"
            s = s.replace(TURN_PREFIX_REGEX, "")
        }
        if (s.startsWith("toward ", ignoreCase = true)) s = s.substring(7)
        if (s.startsWith("onto ", ignoreCase = true)) s = s.substring(5)
        if (s.startsWith("on ", ignoreCase = true)) s = s.substring(3)
        if (s.startsWith("in ", ignoreCase = true)) s = s.substring(3)

        // Transliterate diacritics before stripping non-ASCII characters (e.g., São -> Sao)
        s = OtcPacketBuilder.transliterateAscii(s)

        // Clean to alphanumerics and clamp to 31 characters matching OtcPacketBuilder capacity
        val sanitized = s.replace(STREET_CLEAN_REGEX, " ").replace(WHITESPACE_REGEX, " ").trim()
        return if (sanitized.length > MAX_STREET_LEN) sanitized.take(MAX_STREET_LEN).trim() else sanitized
    }
}
