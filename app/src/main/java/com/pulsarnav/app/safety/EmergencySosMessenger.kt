package com.pulsarnav.app.safety

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import com.pulsarnav.app.data.AppSettings
import com.pulsarnav.app.debug.DebugLogRepository
import com.pulsarnav.app.maintenance.MaintenanceManager
import java.util.Locale

sealed class SosDispatchResult {
    data class SentDirect(
        val destinationPhone: String,
        val message: String,
        val hasLocationFix: Boolean
    ) : SosDispatchResult()

    data class FallbackComposerOpened(
        val destinationPhone: String,
        val reason: String
    ) : SosDispatchResult()

    data class Failed(val reason: String) : SosDispatchResult()
}

/**
 * Safe ICE Emergency SOS SMS builder and dispatcher with GPS pin attachment,
 * debounce guard, phone validation, and SMS-composer fallback.
 */
object EmergencySosMessenger {

    private const val SOS_DEBOUNCE_MS = 3_000L
    private const val MAX_NOTES_LENGTH = 80
    private val PUBLIC_EMERGENCY_SHORTCODES = setOf(
        "100", "101", "102", "108", "112", "123", "911", "999"
    )

    private val smsLock = Any()
    @Volatile
    private var lastSentElapsedMs: Long = 0L

    fun normalizePhoneNumber(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val trimmed = raw.trim()
        val sb = StringBuilder(trimmed.length)
        trimmed.forEachIndexed { idx, ch ->
            when {
                ch.isDigit() -> sb.append(ch)
                ch == '+' && idx == 0 -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun isValidIceRecipient(rawPhone: String?, countrySosNumber: String = ""): Boolean {
        val clean = normalizePhoneNumber(rawPhone)
        val digitsOnly = clean.filter { it.isDigit() }
        if (digitsOnly.length < 5) return false
        val cleanCountrySos = normalizePhoneNumber(countrySosNumber).filter { it.isDigit() }
        if (cleanCountrySos.isNotEmpty() && digitsOnly == cleanCountrySos) return false
        if (digitsOnly in PUBLIC_EMERGENCY_SHORTCODES) return false
        return true
    }

    fun formatCoordinatesSummary(lat: Double?, lng: Double?): String? {
        if (!isValidCoordinates(lat, lng)) return null
        return String.format(Locale.US, "%.5f, %.5f", lat!!, lng!!)
    }

    fun isDebounced(previousSentMs: Long, nowMs: Long): Boolean {
        if (previousSentMs <= 0L || nowMs < previousSentMs) return false
        return (nowMs - previousSentMs) < SOS_DEBOUNCE_MS
    }

    fun buildSosMessage(
        riderName: String,
        bikeName: String,
        bikeRegNumber: String,
        bloodGroup: String,
        medicalNotes: String,
        lat: Double?,
        lng: Double?,
        accuracyMeters: Float? = null,
        odometerKm: Double? = null
    ): String {
        val who = riderName.trim().ifBlank { "PulsarNav Rider" }
        val lines = mutableListOf<String>()
        lines.add("SOS ALERT! $who needs help.")

        if (isValidCoordinates(lat, lng)) {
            val accTag = accuracyMeters?.takeIf { it > 0f && it <= 5000f }
                ?.let { " (~${it.toInt()}m)" }
                ?: ""
            lines.add(
                String.format(
                    Locale.US,
                    "Location%s: https://maps.google.com/?q=%.6f,%.6f",
                    accTag,
                    lat!!,
                    lng!!
                )
            )
        } else {
            lines.add("Location: GPS fix unavailable right now")
        }

        val infoParts = mutableListOf<String>()
        val cleanBike = bikeName.trim()
        val cleanReg = bikeRegNumber.trim()
        if (cleanBike.isNotBlank()) {
            infoParts.add(
                if (cleanReg.isNotBlank()) "Bike: $cleanBike ($cleanReg)" else "Bike: $cleanBike"
            )
        }
        val cleanBlood = bloodGroup.trim()
        if (cleanBlood.isNotBlank() && !cleanBlood.equals("Not Specified", ignoreCase = true)) {
            infoParts.add("Blood: $cleanBlood")
        }
        val cleanNotes = medicalNotes.trim()
        if (cleanNotes.isNotBlank() && !cleanNotes.equals("No known allergies", ignoreCase = true)) {
            val clipped = if (cleanNotes.length > MAX_NOTES_LENGTH) {
                cleanNotes.take(MAX_NOTES_LENGTH - 1).trimEnd() + "…"
            } else {
                cleanNotes
            }
            infoParts.add("Med: $clipped")
        }
        if (odometerKm != null && odometerKm > 0.0) {
            infoParts.add(String.format(Locale.US, "ODO: %.0f km", odometerKm))
        }
        if (infoParts.isNotEmpty()) {
            lines.add(infoParts.joinToString(" | "))
        }
        return lines.joinToString("\n")
    }

    fun hasSendSmsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

    fun hasLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun resolveBestLastKnownLocation(context: Context): Location? {
        if (!hasLocationPermission(context)) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        var best: Location? = null
        for (provider in providers) {
            val loc = try {
                lm.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: Exception) {
                null
            } ?: continue
            if (!isValidCoordinates(loc.latitude, loc.longitude)) continue
            val currentBest = best
            if (currentBest == null || loc.time > currentBest.time + 5_000L ||
                (kotlin.math.abs(loc.time - currentBest.time) <= 5_000L && loc.accuracy < currentBest.accuracy)
            ) {
                best = loc
            }
        }
        return best
    }

    fun buildSosMessageFromAppState(context: Context, settings: AppSettings): Pair<String, Boolean> {
        val loc = resolveBestLastKnownLocation(context)
        val odoKm = try {
            MaintenanceManager.getInstance(context).status.value.totalOdometerKm
        } catch (_: Exception) {
            0.0
        }
        val msg = buildSosMessage(
            riderName = settings.riderName,
            bikeName = settings.bikeName,
            bikeRegNumber = settings.bikeRegNumber,
            bloodGroup = settings.riderBloodGroup,
            medicalNotes = settings.medicalNotes,
            lat = loc?.latitude,
            lng = loc?.longitude,
            accuracyMeters = loc?.accuracy,
            odometerKm = odoKm
        )
        return msg to (loc != null)
    }

    fun sendSosToIce(
        context: Context,
        settings: AppSettings,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): SosDispatchResult {
        val countrySos = settings.getActiveCountryProfile().sosNumber
        val cleanPhone = normalizePhoneNumber(settings.emergencyContactPhone)
        if (!isValidIceRecipient(cleanPhone, countrySos)) {
            return SosDispatchResult.Failed("Configure a personal ICE phone number first.")
        }

        synchronized(smsLock) {
            if (isDebounced(lastSentElapsedMs, nowElapsedMs)) {
                return SosDispatchResult.Failed("SOS alert was just dispatched — wait a moment before resending.")
            }
        }

        val (message, hasFix) = buildSosMessageFromAppState(context, settings)
        val masked = DebugLogRepository.maskPhoneNumber(cleanPhone)

        if (!hasSendSmsPermission(context)) {
            return if (openSmsComposer(context, cleanPhone, message)) {
                SosDispatchResult.FallbackComposerOpened(cleanPhone, "SMS permission disabled — opened Messages draft for $masked")
            } else {
                SosDispatchResult.Failed("SEND_SMS permission is required to send SOS SMS.")
            }
        }

        return try {
            val smsManager = resolveDefaultSmsManager(context)
            if (smsManager == null) {
                return if (openSmsComposer(context, cleanPhone, message)) {
                    SosDispatchResult.FallbackComposerOpened(cleanPhone, "Direct SMS service unavailable — opened Messages draft")
                } else {
                    SosDispatchResult.Failed("SMS service unavailable on this device.")
                }
            }
            val parts = smsManager.divideMessage(message)
            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(cleanPhone, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(cleanPhone, null, message, null, null)
            }
            synchronized(smsLock) {
                lastSentElapsedMs = nowElapsedMs
            }
            DebugLogRepository.telephony("SOS", "Emergency SOS SMS sent to $masked (gpsFix=$hasFix)")
            SosDispatchResult.SentDirect(cleanPhone, message, hasFix)
        } catch (e: Exception) {
            DebugLogRepository.error("SOS", "Direct SOS SMS failed for $masked: ${e.message}")
            if (openSmsComposer(context, cleanPhone, message)) {
                SosDispatchResult.FallbackComposerOpened(cleanPhone, "Direct SMS failed — opened Messages draft")
            } else {
                SosDispatchResult.Failed("Failed to send SOS SMS: ${e.message ?: "unknown error"}")
            }
        }
    }

    fun openSmsComposer(context: Context, rawPhone: String, message: String): Boolean {
        val cleanPhone = normalizePhoneNumber(rawPhone)
        if (cleanPhone.isBlank()) return false
        return try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(cleanPhone)}")).apply {
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun isValidCoordinates(lat: Double?, lng: Double?): Boolean {
        if (lat == null || lng == null) return false
        if (lat.isNaN() || lng.isNaN()) return false
        if (lat == 0.0 && lng == 0.0) return false
        return lat in -90.0..90.0 && lng in -180.0..180.0
    }

    @Suppress("DEPRECATION")
    private fun resolveDefaultSmsManager(context: Context): SmsManager? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val base = context.getSystemService(SmsManager::class.java)
            val defaultSubId = SubscriptionManager.getDefaultSmsSubscriptionId()
            if (base != null && defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                return base.createForSubscriptionId(defaultSubId)
            }
            return base
        }
        val defaultSubId = SubscriptionManager.getDefaultSmsSubscriptionId()
        if (defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            return SmsManager.getSmsManagerForSubscriptionId(defaultSubId)
        }
        return SmsManager.getDefault()
    }
}
