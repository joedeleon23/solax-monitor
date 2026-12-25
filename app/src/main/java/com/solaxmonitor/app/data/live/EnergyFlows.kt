package com.solaxmonitor.app.data.live

/** Every way power can go. The last one happens only with a schedule, feed-in or remote control. */
enum class FlowPath {
    SolarToHome, SolarToBattery, SolarToGrid, BatteryToHome, GridToHome, GridToBattery, BatteryToGrid,
}

/**
 * Splits one reading into paths, in W. SolaX reports only the four totals, so the split follows the documented
 * Self Use order: PV goes to the load, then the battery, then the grid. With [batteryFirst], the battery comes first.
 * A path never carries more than its receiver gets, so conversion losses belong to no path.
 */
fun energyFlows(reading: LiveSnapshot, batteryFirst: Boolean): Map<FlowPath, Double> {
    val grid = if (reading.mode == OperatingMode.OffGrid) 0.0 else reading.gridWatts ?: 0.0
    val battery = reading.batteryWatts ?: 0.0
    var solar = (reading.pvWatts ?: 0.0).coerceAtLeast(0.0)
    var home = (reading.loadWatts ?: 0.0).coerceAtLeast(0.0)
    var charging = battery.coerceAtLeast(0.0)
    var discharging = (-battery).coerceAtLeast(0.0)
    var exported = grid.coerceAtLeast(0.0)
    var imported = (-grid).coerceAtLeast(0.0)
    val flows = mutableMapOf<FlowPath, Double>()

    fun solarToHome() = minOf(solar, home).also { solar -= it; home -= it; flows[FlowPath.SolarToHome] = it }
    fun solarToBattery() = minOf(solar, charging).also { solar -= it; charging -= it; flows[FlowPath.SolarToBattery] = it }
    if (batteryFirst) {
        solarToBattery()
        solarToHome()
    } else {
        solarToHome()
        solarToBattery()
    }
    minOf(solar, exported).also { exported -= it; flows[FlowPath.SolarToGrid] = it }
    minOf(discharging, home).also { discharging -= it; home -= it; flows[FlowPath.BatteryToHome] = it }
    minOf(imported, home).also { imported -= it; flows[FlowPath.GridToHome] = it }
    minOf(imported, charging).also { flows[FlowPath.GridToBattery] = it }
    minOf(discharging, exported).also { flows[FlowPath.BatteryToGrid] = it }
    return flows.filterValues { it >= SMALLEST_FLOW_WATTS }
}

/** False if a value is missing. Then having no path does not mean that no power is flowing. */
fun canSplit(reading: LiveSnapshot): Boolean = reading.pvWatts != null && reading.loadWatts != null &&
    reading.batteryWatts != null && (reading.mode == OperatingMode.OffGrid || reading.gridWatts != null)

/** Less than this is measurement noise. */
private const val SMALLEST_FLOW_WATTS = 10.0
