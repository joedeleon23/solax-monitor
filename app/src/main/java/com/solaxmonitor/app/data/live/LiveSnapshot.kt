package com.solaxmonitor.app.data.live

import com.solaxmonitor.app.data.api.BatteryLiveDto
import com.solaxmonitor.app.data.api.InverterLiveDto
import com.solaxmonitor.app.data.api.PlantTotalsDto
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlinx.serialization.Serializable

/** Names from Appendix 6. Detected from the inverter status on every refresh; there is no setting for it. */
enum class OperatingMode {
    OffGrid, Normal, EpsCheck, Waiting, SelfCheck, Fault, PermanentFault, Updating, Idle, Standby, Other, Unknown,
}

fun operatingMode(deviceStatus: Int?): OperatingMode = when (deviceStatus) {
    null -> OperatingMode.Unknown
    107, 139 -> OperatingMode.OffGrid
    106 -> OperatingMode.EpsCheck
    102, in 130..138, in 141..147, in 150..155, 160, in 174..177, in 1301..1309 -> OperatingMode.Normal
    100 -> OperatingMode.Waiting
    101, 108 -> OperatingMode.SelfCheck
    103 -> OperatingMode.Fault
    104 -> OperatingMode.PermanentFault
    105 -> OperatingMode.Updating
    109 -> OperatingMode.Idle
    110 -> OperatingMode.Standby
    else -> OperatingMode.Other
}

/** One reading. Null means SolaX did not report the value, which is not the same as 0. */
@Serializable
data class LiveSnapshot(
    val mode: OperatingMode,
    val pvWatts: Double?,
    /** Calculated by the app. SolaX has no live load field. */
    val loadWatts: Double?,
    /** Positive: export. Negative: import. */
    val gridWatts: Double?,
    /** Positive: charging. Negative: discharging. */
    val batteryWatts: Double?,
    val batteryPercent: Double?,
    val dailyYieldKwh: Double?,
    val totalYieldKwh: Double?,
    /** When the inverter reported, not when the app asked. */
    val measuredAtMillis: Long?,
    val fetchedAtMillis: Long,
    /** Power per PV input, in order: PV1, PV2 and so on. Empty if not reported. */
    val pvInputWatts: List<Double> = emptyList(),
    /** What the inverter delivers: backup (EPS) output off-grid, AC output otherwise. */
    val acWatts: Double? = null,
    val details: LiveDetails = LiveDetails(),
)

fun liveSnapshot(
    inverter: InverterLiveDto,
    batteries: List<BatteryLiveDto>,
    nowMillis: Long,
    totals: PlantTotalsDto? = null,
    pvCapacityKwp: Double? = null,
): LiveSnapshot {
    val mode = operatingMode(inverter.deviceStatus)
    val pvInputs = pvInputs(inverter)
    val acWatts = acWatts(mode, inverter)
    return LiveSnapshot(
        mode = mode,
        pvWatts = inverter.pvTotal ?: sumOrNull(pvInputs),
        loadWatts = loadWatts(mode, acWatts, inverter.gridPower),
        gridWatts = inverter.gridPower,
        batteryWatts = sumOrNull(batteries.map { it.chargeDischargePower }),
        batteryPercent = batteries.mapNotNull { it.batterySoc }.takeIf { it.isNotEmpty() }?.average(),
        dailyYieldKwh = inverter.dailyYield,
        totalYieldKwh = inverter.totalYield,
        measuredAtMillis = measuredAtMillis(inverter),
        fetchedAtMillis = nowMillis,
        pvInputWatts = pvInputs,
        acWatts = acWatts,
        details = liveDetails(inverter, batteries, totals, pvCapacityKwp),
    )
}

private fun pvInputs(inverter: InverterLiveDto): List<Double> = inverter.mpptMap.orEmpty()
    .mapNotNull { (name, watts) ->
        val number = MPPT_POWER.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull()
        if (number == null || watts == null) null else number to watts
    }
    .sortedBy { it.first }
    .map { it.second }

private fun acWatts(mode: OperatingMode, inverter: InverterLiveDto): Double? =
    if (mode == OperatingMode.OffGrid) {
        sumOrNull(listOf(inverter.eps1, inverter.eps2, inverter.eps3))
    } else {
        inverter.totalActivePower ?: sumOrNull(listOf(inverter.ac1, inverter.ac2, inverter.ac3))
    }

/** See "Operating mode" in docs/solax/api-spec.md. Both formulas were checked against real days. */
private fun loadWatts(mode: OperatingMode, acWatts: Double?, gridWatts: Double?): Double? = when (mode) {
    OperatingMode.OffGrid -> acWatts
    // Slightly below zero is measurement noise. Further below, the formula does not fit, so show nothing.
    OperatingMode.Normal ->
        if (acWatts == null || gridWatts == null) null
        else (acWatts - gridWatts).takeIf { it >= -NOISE_WATTS }?.coerceAtLeast(0.0)
    else -> null
}

private fun sumOrNull(values: Collection<Double?>): Double? = values.filterNotNull().takeIf { it.isNotEmpty() }?.sum()

fun measuredAtMillis(inverter: InverterLiveDto): Long? = inverter.dataTime?.let(::parseMillis)

private fun parseMillis(time: String): Long? = try {
    OffsetDateTime.parse(time).toInstant().toEpochMilli()
} catch (_: DateTimeParseException) {
    null
}

// The documentation writes mppt1Power, the live API sends MPPT1Power.
private val MPPT_POWER = Regex("mppt(\\d+)Power", RegexOption.IGNORE_CASE)
private const val NOISE_WATTS = 50.0
