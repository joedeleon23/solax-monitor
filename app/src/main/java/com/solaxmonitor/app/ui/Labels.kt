package com.solaxmonitor.app.ui

import androidx.annotation.StringRes
import com.solaxmonitor.app.R
import com.solaxmonitor.app.data.ChargeSource
import com.solaxmonitor.app.data.Priority
import com.solaxmonitor.app.data.api.ApiError
import com.solaxmonitor.app.data.audit.AuditEvent
import com.solaxmonitor.app.data.audit.AuditResult
import com.solaxmonitor.app.data.live.OperatingMode
import com.solaxmonitor.app.data.live.WorkMode

@get:StringRes
val ApiError.message: Int
    get() = when (this) {
        ApiError.NotConfigured -> R.string.error_not_configured
        ApiError.Offline -> R.string.error_offline
        ApiError.Authentication -> R.string.error_authentication
        ApiError.Permission -> R.string.error_permission
        ApiError.RateLimited -> R.string.error_rate_limited
        ApiError.Server -> R.string.error_server
        ApiError.Unexpected -> R.string.error_unexpected
    }

@get:StringRes
val OperatingMode.label: Int
    get() = when (this) {
        OperatingMode.OffGrid -> R.string.mode_off_grid
        OperatingMode.Normal -> R.string.mode_normal
        OperatingMode.EpsCheck -> R.string.mode_eps_check
        OperatingMode.Waiting -> R.string.mode_waiting
        OperatingMode.SelfCheck -> R.string.mode_self_check
        OperatingMode.Fault -> R.string.mode_fault
        OperatingMode.PermanentFault -> R.string.mode_permanent_fault
        OperatingMode.Updating -> R.string.mode_updating
        OperatingMode.Idle -> R.string.mode_idle
        OperatingMode.Standby -> R.string.mode_standby
        OperatingMode.Other -> R.string.mode_other
        OperatingMode.Unknown -> R.string.mode_unknown
    }

@get:StringRes
val WorkMode.label: Int
    get() = when (this) {
        WorkMode.SelfUse -> R.string.work_mode_self_use
        WorkMode.FeedInPriority -> R.string.work_mode_feed_in
        WorkMode.BackUp -> R.string.work_mode_back_up
        WorkMode.TimeOfUse -> R.string.work_mode_time_of_use
        WorkMode.ForceTimeUse -> R.string.work_mode_force_time
        WorkMode.PeakDemand -> R.string.work_mode_demand
        WorkMode.ConstantPower -> R.string.work_mode_constant
        WorkMode.RemoteControl -> R.string.work_mode_remote
    }

@get:StringRes
val Priority.label: Int
    get() = when (this) {
        Priority.SelfUse -> R.string.work_mode_self_use
        Priority.BatteryFirst -> R.string.priority_battery
        Priority.LoadFirst -> R.string.priority_load
    }

@get:StringRes
val ChargeSource.label: Int
    get() = when (this) {
        ChargeSource.PvOnly -> R.string.charge_pv_only
        ChargeSource.PvThenGrid -> R.string.charge_pv_then_grid
        ChargeSource.PvAndGrid -> R.string.charge_pv_and_grid
    }

@get:StringRes
val BatteryDirection.label: Int
    get() = when (this) {
        BatteryDirection.Charging -> R.string.battery_charging
        BatteryDirection.Discharging -> R.string.battery_discharging
        BatteryDirection.Idle -> R.string.battery_idle
    }

@get:StringRes
val GridDirection.label: Int
    get() = when (this) {
        GridDirection.Export -> R.string.grid_export
        GridDirection.Import -> R.string.grid_import
        GridDirection.NoFlow -> R.string.grid_no_flow
    }

/** Takes the number as its argument, for example "512 W". */
@get:StringRes
val EnergyUnit.shown: Int
    get() = when (this) {
        EnergyUnit.Watts -> R.string.value_watts
        EnergyUnit.Kilowatts -> R.string.value_kilowatts
        EnergyUnit.KilowattHours -> R.string.value_kilowatt_hours
        EnergyUnit.Percent -> R.string.value_percent
        EnergyUnit.KilowattPeak -> R.string.value_kilowatt_peak
        EnergyUnit.Volts -> R.string.value_volts
        EnergyUnit.Amps -> R.string.value_amps
        EnergyUnit.Hertz -> R.string.value_hertz
        EnergyUnit.Celsius -> R.string.value_celsius
    }

/** The same value for TalkBack, for example "512 watts". */
@get:StringRes
val EnergyUnit.spoken: Int
    get() = when (this) {
        EnergyUnit.Watts -> R.string.value_watts_spoken
        EnergyUnit.Kilowatts -> R.string.value_kilowatts_spoken
        EnergyUnit.KilowattHours -> R.string.value_kilowatt_hours_spoken
        EnergyUnit.Percent -> R.string.value_percent_spoken
        EnergyUnit.KilowattPeak -> R.string.value_kilowatt_peak_spoken
        EnergyUnit.Volts -> R.string.value_volts_spoken
        EnergyUnit.Amps -> R.string.value_amps_spoken
        EnergyUnit.Hertz -> R.string.value_hertz_spoken
        EnergyUnit.Celsius -> R.string.value_celsius_spoken
    }

@get:StringRes
val AuditEvent.label: Int
    get() = when (this) {
        AuditEvent.SignIn -> R.string.event_sign_in
        AuditEvent.TokenRefresh -> R.string.event_token_refresh
        AuditEvent.CredentialsSaved -> R.string.event_credentials_saved
        AuditEvent.CredentialsRemoved -> R.string.event_credentials_removed
        AuditEvent.CredentialsBackedUp -> R.string.event_credentials_backed_up
        AuditEvent.SettingsChanged -> R.string.event_settings_changed
        AuditEvent.ConnectionTest -> R.string.event_connection_test
        AuditEvent.ApiError -> R.string.event_api_error
        AuditEvent.RateLimit -> R.string.event_rate_limit
        AuditEvent.DataExport -> R.string.event_data_export
        AuditEvent.LogCleared -> R.string.event_log_cleared
    }

@get:StringRes
val AuditResult.label: Int
    get() = when (this) {
        AuditResult.Success -> R.string.result_success
        AuditResult.NotConfigured -> R.string.result_not_configured
        AuditResult.Offline -> R.string.result_offline
        AuditResult.Authentication -> R.string.result_authentication
        AuditResult.Permission -> R.string.result_permission
        AuditResult.RateLimited -> R.string.result_rate_limited
        AuditResult.Server -> R.string.result_server
        AuditResult.Unexpected -> R.string.result_unexpected
    }
