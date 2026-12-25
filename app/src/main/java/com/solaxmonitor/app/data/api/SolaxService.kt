package com.solaxmonitor.app.data.api

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames
import retrofit2.http.Body
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query
import retrofit2.http.Url

/**
 * Read-only SolaX endpoints. See docs/solax/api-spec.md.
 * The server address belongs to the account, so every call takes a full URL.
 */
interface SolaxService {
    @FormUrlEncoded
    @POST
    suspend fun token(
        @Url url: String,
        @Field("client_id") clientId: String,
        @Field("client_secret") clientSecret: String,
        @Field("grant_type") grantType: String = "client_credentials",
    ): Envelope<TokenDto>

    @GET
    suspend fun plants(
        @Url url: String,
        @Header("Authorization") authorization: String,
        @Query("businessType") businessType: Int,
        @Query("pageNo") page: Int? = null,
        @Query("plantId") plantId: String? = null,
    ): Envelope<PageDto<PlantDto>>

    /** Energy totals only. This call has no live power values. */
    @GET
    suspend fun plantTotals(
        @Url url: String,
        @Header("Authorization") authorization: String,
        @Query("plantId") plantId: String,
        @Query("businessType") businessType: Int,
    ): Envelope<PlantTotalsDto>

    @GET
    suspend fun inverters(
        @Url url: String,
        @Header("Authorization") authorization: String,
        @Query("plantId") plantId: String,
        @Query("businessType") businessType: Int,
        @Query("deviceType") deviceType: Int = INVERTER,
        @Query("pageNo") page: Int? = null,
    ): Envelope<PageDto<InverterDto>>

    @GET
    suspend fun inverterLive(
        @Url url: String,
        @Header("Authorization") authorization: String,
        @Query("snList") inverterSn: String,
        @Query("businessType") businessType: Int,
        @Query("deviceType") deviceType: Int = INVERTER,
    ): Envelope<List<InverterLiveDto>>

    /** requestSnType 1: asks by inverter serial number and returns all batteries connected to it. */
    @GET
    suspend fun batteriesLive(
        @Url url: String,
        @Header("Authorization") authorization: String,
        @Query("snList") inverterSn: String,
        @Query("businessType") businessType: Int,
        @Query("deviceType") deviceType: Int = BATTERY,
        @Query("requestSnType") requestSnType: Int = 1,
    ): Envelope<List<BatteryLiveDto>>

    /** At most 12 hours per call. */
    @GET
    suspend fun inverterHistory(
        @Url url: String,
        @Header("Authorization") authorization: String,
        @Query("snList") inverterSn: String,
        @Query("startTime") startMillis: Long,
        @Query("endTime") endMillis: Long,
        @Query("timeInterval") minutes: Int,
        @Query("businessType") businessType: Int,
        @Query("deviceType") deviceType: Int = INVERTER,
    ): Envelope<List<InverterLiveDto>>

    /** At most 12 hours per call. */
    @GET
    suspend fun batteryHistory(
        @Url url: String,
        @Header("Authorization") authorization: String,
        @Query("snList") inverterSn: String,
        @Query("startTime") startMillis: Long,
        @Query("endTime") endMillis: Long,
        @Query("timeInterval") minutes: Int,
        @Query("businessType") businessType: Int,
        @Query("deviceType") deviceType: Int = BATTERY,
        @Query("requestSnType") requestSnType: Int = 1,
    ): Envelope<List<BatteryLiveDto>>

    /** A POST in the SolaX API, but it only reads. */
    @POST
    suspend fun energyStats(
        @Url url: String,
        @Header("Authorization") authorization: String,
        @Body request: EnergyStatsRequest,
    ): Envelope<EnergyStatsDto>
}

const val TOKEN_PATH = "/openapi/auth/oauth/token"
const val PLANTS_PATH = "/openapi/v2/plant/page_plant_info"
const val PLANT_TOTALS_PATH = "/openapi/v2/plant/realtime_data"
const val DEVICES_PATH = "/openapi/v2/device/page_device_info"
const val DEVICE_LIVE_PATH = "/openapi/v2/device/realtime_data"
const val DEVICE_HISTORY_PATH = "/openapi/v2/device/history_data"
const val ENERGY_STATS_PATH = "/openapi/v2/plant/energy/get_stat_data"
const val RESIDENTIAL = 1
const val INVERTER = 1
const val BATTERY = 2

@Serializable
data class Envelope<T>(val code: Int, val result: T? = null)

/** Not a data class, so the token can never appear through toString(). */
@Serializable
class TokenDto(
    @SerialName("access_token") val accessToken: String,
    @SerialName("expires_in") val expiresInSeconds: Long,
)

/** One page of a list. [total] and [pages] count the whole list. */
@Serializable
data class PageDto<T>(val records: List<T> = emptyList(), val total: Int? = null, val pages: Int? = null)

/** Address, coordinates and login name are returned too, but deliberately not read. */
@Serializable
data class PlantDto(
    val plantId: String,
    val plantName: String? = null,
    val plantState: Int? = null,
    /** kWp */
    val pvCapacity: Double? = null,
)

/** All in kWh. */
@Serializable
data class PlantTotalsDto(
    val dailyCharged: Double? = null,
    val totalCharged: Double? = null,
    val dailyDischarged: Double? = null,
    val totalDischarged: Double? = null,
    val dailyImported: Double? = null,
    val totalImported: Double? = null,
    val dailyExported: Double? = null,
    val totalExported: Double? = null,
)

@Serializable
data class InverterDto(val deviceSn: String, val deviceModelName: String? = null)

/** Residential systems report power in W. The live API writes EPSL1ActivePower, the documentation epsl1ActivePower. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class InverterLiveDto(
    val deviceStatus: Int? = null,
    val dataTime: String? = null,
    val plantLocalTime: String? = null,
    @SerialName("MPPTTotalInputPower") val pvTotal: Double? = null,
    val mpptMap: Map<String, Double?>? = null,
    val gridPower: Double? = null,
    val totalActivePower: Double? = null,
    @SerialName("acPower1") val ac1: Double? = null,
    @SerialName("acPower2") val ac2: Double? = null,
    @SerialName("acPower3") val ac3: Double? = null,
    @SerialName("EPSL1ActivePower") @JsonNames("epsl1ActivePower") val eps1: Double? = null,
    @SerialName("EPSL2ActivePower") @JsonNames("epsl2ActivePower") val eps2: Double? = null,
    @SerialName("EPSL3ActivePower") @JsonNames("epsl3ActivePower") val eps3: Double? = null,
    val dailyYield: Double? = null,
    val totalYield: Double? = null,
    val acVoltage1: Double? = null,
    val acVoltage2: Double? = null,
    val acVoltage3: Double? = null,
    val acCurrent1: Double? = null,
    val acCurrent2: Double? = null,
    val acCurrent3: Double? = null,
    val acFrequency1: Double? = null,
    val gridFrequency: Double? = null,
    @SerialName("EPSL1Voltage") @JsonNames("epsl1Voltage") val epsVoltage1: Double? = null,
    @SerialName("EPSL2Voltage") @JsonNames("epsl2Voltage") val epsVoltage2: Double? = null,
    @SerialName("EPSL3Voltage") @JsonNames("epsl3Voltage") val epsVoltage3: Double? = null,
    @SerialName("EPSL1Current") @JsonNames("epsl1Current") val epsCurrent1: Double? = null,
    @SerialName("EPSL2Current") @JsonNames("epsl2Current") val epsCurrent2: Double? = null,
    @SerialName("EPSL3Current") @JsonNames("epsl3Current") val epsCurrent3: Double? = null,
    val inverterTemperature: Double? = null,
)

@Serializable
data class BatteryLiveDto(
    val plantLocalTime: String? = null,
    @SerialName("batterySOC") val batterySoc: Double? = null,
    val chargeDischargePower: Double? = null,
    val batteryVoltage: Double? = null,
    val batteryCurrent: Double? = null,
    val batteryTemperature: Double? = null,
    @SerialName("batterySOH") val batterySoh: Double? = null,
    val batteryCycleTimes: Double? = null,
    val batteryRemainings: Double? = null,
)

/** [dateType] 1: [date] is a year, one row per month. 2: [date] is a month such as 2026-12, one row per day. */
@Serializable
data class EnergyStatsRequest(val plantId: String, val dateType: Int, val date: String, val businessType: Int)

@Serializable
data class EnergyStatsDto(@SerialName("plantEnergyStatDataList") val rows: List<EnergyRowDto> = emptyList())

@Serializable
data class EnergyRowDto(
    val date: String? = null,
    val pvGeneration: Double? = null,
    val loadConsumption: Double? = null,
    val importEnergy: Double? = null,
    val exportEnergy: Double? = null,
    val batteryCharged: Double? = null,
    val batteryDischarged: Double? = null,
)
