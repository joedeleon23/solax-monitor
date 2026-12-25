package com.solaxmonitor.app.data.live

import com.solaxmonitor.app.data.api.BatteryLiveDto
import com.solaxmonitor.app.data.api.InverterLiveDto
import com.solaxmonitor.app.data.api.PlantTotalsDto
import kotlinx.serialization.Serializable

/** Only known when the inverter status names it. A plain "Normal" or "EPS" status does not. */
enum class WorkMode { SelfUse, FeedInPriority, BackUp, TimeOfUse, ForceTimeUse, PeakDemand, ConstantPower, RemoteControl }

/** Names from Appendix 6. */
fun workMode(deviceStatus: Int?): WorkMode? = when (deviceStatus) {
    150, 174 -> WorkMode.SelfUse
    153, 175 -> WorkMode.FeedInPriority
    152 -> WorkMode.BackUp
    in 131..135 -> WorkMode.TimeOfUse
    151 -> WorkMode.ForceTimeUse
    154 -> WorkMode.PeakDemand
    155 -> WorkMode.ConstantPower
    130, in 1301..1309 -> WorkMode.RemoteControl
    else -> null
}

/** One PV input or one AC phase. [number] is 1 for MPPT1 or L1. */
@Serializable
data class PowerLine(val number: Int, val volts: Double?, val amps: Double?, val watts: Double?)

@Serializable
data class BatteryDetails(
    val volts: Double?,
    val amps: Double?,
    val celsius: Double?,
    val remainingKwh: Double?,
    val healthPercent: Double?,
    val cycles: Double?,
)

/** From the plant, in kWh. */
@Serializable
data class EnergyTotals(
    val chargedToday: Double?,
    val dischargedToday: Double?,
    val importedToday: Double?,
    val exportedToday: Double?,
    val charged: Double?,
    val discharged: Double?,
    val imported: Double?,
    val exported: Double?,
)

/** What the detail screens show. Null or empty means SolaX did not report it. */
@Serializable
data class LiveDetails(
    val workMode: WorkMode? = null,
    val pvInputs: List<PowerLine> = emptyList(),
    val pvCapacityKwp: Double? = null,
    /** The side of the inverter that is connected to the grid. */
    val ac: List<PowerLine> = emptyList(),
    val eps: List<PowerLine> = emptyList(),
    val gridHertz: Double? = null,
    val inverterCelsius: Double? = null,
    val batteries: List<BatteryDetails> = emptyList(),
    val energy: EnergyTotals? = null,
)

fun liveDetails(
    inverter: InverterLiveDto,
    batteries: List<BatteryLiveDto>,
    totals: PlantTotalsDto?,
    pvCapacityKwp: Double?,
) = LiveDetails(
    workMode = workMode(inverter.deviceStatus),
    pvInputs = pvLines(inverter.mpptMap.orEmpty()),
    pvCapacityKwp = pvCapacityKwp,
    ac = with(inverter) {
        phases(listOf(acVoltage1, acVoltage2, acVoltage3), listOf(acCurrent1, acCurrent2, acCurrent3), listOf(ac1, ac2, ac3))
    },
    eps = with(inverter) {
        phases(
            listOf(epsVoltage1, epsVoltage2, epsVoltage3),
            listOf(epsCurrent1, epsCurrent2, epsCurrent3),
            listOf(eps1, eps2, eps3),
        )
    },
    gridHertz = inverter.gridFrequency ?: inverter.acFrequency1,
    inverterCelsius = inverter.inverterTemperature,
    batteries = batteries.map {
        BatteryDetails(
            it.batteryVoltage, it.batteryCurrent, it.batteryTemperature,
            it.batteryRemainings, it.batterySoh, it.batteryCycleTimes,
        )
    }.filter { it != BatteryDetails(null, null, null, null, null, null) },
    energy = totals?.let {
        EnergyTotals(
            it.dailyCharged, it.dailyDischarged, it.dailyImported, it.dailyExported,
            it.totalCharged, it.totalDischarged, it.totalImported, it.totalExported,
        )
    },
)

private fun phases(volts: List<Double?>, amps: List<Double?>, watts: List<Double?>): List<PowerLine> =
    List(volts.size) { PowerLine(it + 1, volts[it], amps[it], watts[it]) }.filter(::hasValue)

/** The documentation writes mppt1Voltage, the live API sends MPPT1Voltage. */
private fun pvLines(mppt: Map<String, Double?>): List<PowerLine> {
    val values = mppt.mapKeys { it.key.lowercase() }
    return values.keys.mapNotNull { MPPT_NUMBER.find(it)?.groupValues?.get(1)?.toIntOrNull() }.distinct().sorted()
        .map { PowerLine(it, values["mppt${it}voltage"], values["mppt${it}current"], values["mppt${it}power"]) }
        .filter(::hasValue)
}

private fun hasValue(line: PowerLine) = line.volts != null || line.amps != null || line.watts != null

private val MPPT_NUMBER = Regex("^mppt(\\d+)")
