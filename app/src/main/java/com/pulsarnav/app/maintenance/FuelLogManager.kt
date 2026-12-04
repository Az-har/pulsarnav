package com.pulsarnav.app.maintenance

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private object FuelDateFormatter {
    @Volatile
    private var cachedLocale: Locale? = null
    @Volatile
    private var cachedFormatter: DateTimeFormatter? = null

    fun format(timestampMs: Long): String {
        val locale = Locale.getDefault()
        val fmt = if (locale == cachedLocale && cachedFormatter != null) {
            cachedFormatter!!
        } else {
            DateTimeFormatter.ofPattern("dd MMM yyyy", locale).also {
                cachedFormatter = it
                cachedLocale = locale
            }
        }
        return Instant.ofEpochMilli(timestampMs).atZone(ZoneId.systemDefault()).format(fmt)
    }
}

data class FuelEntry(
    val id: String,
    val timestampMs: Long,
    val odometerKm: Double,
    val liters: Double,
    val totalCostInr: Double,
    val calculatedKmpl: Double?,
    val isFullTank: Boolean = true
) {
    val formattedDate: String
        get() = FuelDateFormatter.format(timestampMs)
}

data class FuelStats(
    val averageKmpl: Double,
    val totalSpentInr: Double,
    val costPerKm: Double
)

class FuelLogManager private constructor(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("pulsarnav_fuel", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_FUEL_LIST = "saved_fuel_entries"

        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: FuelLogManager? = null

        fun getInstance(context: Context): FuelLogManager {
            return instance ?: synchronized(this) {
                instance ?: FuelLogManager(context.applicationContext).also { instance = it }
            }
        }
    }

    private val stateLock = Any()
    private val _entries = MutableStateFlow<List<FuelEntry>>(loadEntries())
    val entries: StateFlow<List<FuelEntry>> = _entries.asStateFlow()

    private val _stats = MutableStateFlow(FuelEconomyCalculator.computeStats(_entries.value))
    val stats: StateFlow<FuelStats> = _stats.asStateFlow()

    fun addFuelEntry(
        odometerKm: Double,
        liters: Double,
        totalCostInr: Double,
        isFullTank: Boolean = true
    ): FuelEntry {
        val entry = FuelEntry(
            id = UUID.randomUUID().toString(),
            timestampMs = System.currentTimeMillis(),
            odometerKm = odometerKm,
            liters = liters,
            totalCostInr = totalCostInr,
            calculatedKmpl = null,
            isFullTank = isFullTank
        )

        val recalculated = synchronized(stateLock) {
            val current = _entries.value.toMutableList()
            current.add(0, entry)
            FuelEconomyCalculator.recalculateChainedStats(current).also { updated ->
                _entries.value = updated
                _stats.value = FuelEconomyCalculator.computeStats(updated)
            }
        }
        saveEntries(recalculated)

        val maintenanceManager = MaintenanceManager.getInstance(context)
        val currentBikeOdo = maintenanceManager.status.value.totalOdometerKm
        val syncedOdo = FuelEconomyCalculator.computeSyncedOdometerAfterAdd(currentBikeOdo, odometerKm)
        if (kotlin.math.abs(syncedOdo - currentBikeOdo) >= 0.05) {
            maintenanceManager.setOdometer(syncedOdo)
        }
        return recalculated.firstOrNull { it.id == entry.id } ?: entry
    }

    fun updateFuelEntry(
        id: String,
        odometerKm: Double,
        liters: Double,
        totalCostInr: Double,
        isFullTank: Boolean? = null
    ): FuelEntry? {
        var oldEntryOdoKm = 0.0
        var updatedEntry: FuelEntry? = null
        val recalculated = synchronized(stateLock) {
            val current = _entries.value.toMutableList()
            val index = current.indexOfFirst { it.id == id }
            if (index == -1) return null

            val old = current[index]
            oldEntryOdoKm = old.odometerKm
            val updated = old.copy(
                odometerKm = odometerKm,
                liters = liters,
                totalCostInr = totalCostInr,
                isFullTank = isFullTank ?: old.isFullTank
            )
            updatedEntry = updated
            current[index] = updated
            FuelEconomyCalculator.recalculateChainedStats(current).also { nextList ->
                _entries.value = nextList
                _stats.value = FuelEconomyCalculator.computeStats(nextList)
            }
        }
        saveEntries(recalculated)
        val maintenanceManager = MaintenanceManager.getInstance(context)
        val currentBikeOdo = maintenanceManager.status.value.totalOdometerKm
        val syncedOdo = FuelEconomyCalculator.computeSyncedOdometerAfterUpdate(
            currentBikeOdoKm = currentBikeOdo,
            oldEntryOdoKm = oldEntryOdoKm,
            allUpdatedEntries = recalculated
        )
        if (kotlin.math.abs(syncedOdo - currentBikeOdo) >= 0.05) {
            maintenanceManager.setOdometer(syncedOdo)
        }
        return recalculated.firstOrNull { it.id == id } ?: updatedEntry
    }

    fun deleteFuelEntry(id: String): Boolean {
        val recalculated = synchronized(stateLock) {
            val current = _entries.value.toMutableList()
            if (!current.removeAll { it.id == id }) return false
            FuelEconomyCalculator.recalculateChainedStats(current).also { updated ->
                _entries.value = updated
                _stats.value = FuelEconomyCalculator.computeStats(updated)
            }
        }
        saveEntries(recalculated)
        return true
    }

    /**
     * Imports an external list of fuel entries (e.g. from Data Vault),
     * preventing duplicates by ID and recalculating mileage stats.
     */
    fun importFuelEntries(importedList: List<FuelEntry>): Int {
        var addedCount = 0
        val recalculated = synchronized(stateLock) {
            val current = _entries.value.toMutableList()
            val existingIds = current.mapTo(HashSet()) { it.id }
            for (item in importedList) {
                if (existingIds.add(item.id)) {
                    current.add(item)
                    addedCount++
                }
            }
            if (addedCount <= 0) return 0
            FuelEconomyCalculator.recalculateChainedStats(current).also { updated ->
                _entries.value = updated
                _stats.value = FuelEconomyCalculator.computeStats(updated)
            }
        }
        saveEntries(recalculated)
        return addedCount
    }

    private fun saveEntries(list: List<FuelEntry>) {
        val array = JSONArray()
        for (e in list) {
            val obj = JSONObject().apply {
                put("id", e.id)
                put("timestampMs", e.timestampMs)
                put("odometerKm", e.odometerKm)
                put("liters", e.liters)
                put("totalCostInr", e.totalCostInr)
                put("isFullTank", e.isFullTank)
                if (e.calculatedKmpl != null) put("calculatedKmpl", e.calculatedKmpl)
            }
            array.put(obj)
        }
        prefs.edit().putString(KEY_FUEL_LIST, array.toString()).apply()
    }

    private fun loadEntries(): List<FuelEntry> {
        val raw = prefs.getString(KEY_FUEL_LIST, null) ?: return emptyList()
        val list = mutableListOf<FuelEntry>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(
                    FuelEntry(
                        id = obj.getString("id"),
                        timestampMs = obj.getLong("timestampMs"),
                        odometerKm = obj.getDouble("odometerKm"),
                        liters = obj.getDouble("liters"),
                        totalCostInr = obj.getDouble("totalCostInr"),
                        calculatedKmpl = if (obj.has("calculatedKmpl") && !obj.isNull("calculatedKmpl")) {
                            obj.getDouble("calculatedKmpl")
                        } else {
                            null
                        },
                        isFullTank = obj.optBoolean("isFullTank", true)
                    )
                )
            }
        } catch (_: Exception) {}
        return FuelEconomyCalculator.recalculateChainedStats(list)
    }
}
