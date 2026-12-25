# SolaX Developer Platform API: specification

**Source:** the official developer portal documentation, read on 2026-12-24 and checked against the live API the same day. The original text belongs to SolaX and is not in this repository. Read it in the developer portal. Anything not listed here must not be used in code.

## Confirmed

### Base URL
Specific to the account: portal, **My account** (top right), **API Call URL**. On the development PC it is stored in `Solax_APICall`. The documentation's example uses `https://openapi-eu.solaxcloud.com`.

### Get an application access token
`POST /openapi/auth/oauth/token`, body `application/x-www-form-urlencoded`

| Field | Required | Value |
|---|---|---|
| `client_id` | Yes | From the application |
| `client_secret` | Yes | From the application |
| `grant_type` | Yes | `client_credentials` |

Response:

| Field | Type | Notes |
|---|---|---|
| `code` | integer | `0` is success, anything else is a failure |
| `message` | string | Error message |
| `result.access_token` | string | |
| `result.token_type` | string | `bearer` in the example |
| `result.expires_in` | integer | `2591999` in the example, consistent with 30 days in seconds |
| `result.scope` | string | Default `all` |
| `result.grant_type` | string | |
| `result.auth_station` | string | Default `all` for this grant type |

- Default validity is 30 days. Calling other APIs does not extend it.
- To extend it, call this same endpoint again. No `refresh_token` is listed for this grant type.

### Authenticate every other call
Header `Authorization: bearer <access_token>`. The `b` must be lowercase, followed by one space. A missing or expired token returns an authentication failure error.

### Common response for data calls
`code` (integer), `message` (string), `result` (data). **Success is `10000`**, unlike the token call, where success is `0`.

Paged results contain `total`, `pages`, `current`, `size` (10 in the examples) and `records` (list). `total` is documented as an integer for plants and a string for devices, so accept both.

### Plant list
`GET /openapi/v2/plant/page_plant_info`

Returns all plants covered by the application. Shared plants are excluded.

| Parameter | Type | Required | Notes |
|---|---|---|---|
| `businessType` | integer | Yes | `1` residential, `4` commercial and industrial |
| `plantId` | string | No | |
| `plantName` | string | No | |
| `pageNo` | integer | No | Default 1. The app reads all pages, up to 50 |

| Record field | Type | Notes |
|---|---|---|
| `plantId` | string | |
| `plantName` | string | |
| `loginName` | string | Personal data: do not store |
| `batteryCapacity` | double | kWh |
| `pvCapacity` | double | kWp |
| `createTime` | string | UTC, ISO 8601 |
| `plantTimeZone` | string | Documented as IANA, but the example is `(UTC+01:00)Amsterdam, Berlin, ...`. Parse defensively |
| `plantState` | integer | Appendix 2 |
| `plantAddress`, `longitude`, `latitude` | string, double, double | Personal data: do not store |
| `electricityPriceUnit` | string | Currency code |

### Device list
`GET /openapi/v2/device/page_device_info`

| Parameter | Type | Required | Notes |
|---|---|---|---|
| `deviceType` | integer | Yes | Appendix 3. The example uses `1` and returns an inverter |
| `businessType` | integer | Yes | `1` residential, `4` commercial and industrial |
| `plantId` | long | No | |
| `deviceSn` | string | No | |
| `pageNo` | integer | No | Default 1 |

Record fields by device:

| Field | Type | Inverter | Battery | Meter | EV charger | Notes |
|---|---|---|---|---|---|---|
| `registerNo` | string | Yes | Yes | Yes | Yes | Registration number |
| `deviceSn` | string | Yes | Yes | Yes | Yes | |
| `deviceModel` | integer | Yes | Yes | Yes | Yes | Appendix 4 |
| `plantId` | string | Yes | Yes | Yes | Yes | |
| `onlineStatus` | integer | Yes | Yes | Yes | Yes | `0` offline, `1` online |
| `deviceModelName` | string | Yes | Yes | | | |
| `ratedPower` | string | Yes | | | Yes | kW |
| `armVersion` | string | Yes | | | Yes | |
| `dspVersion` | string | Yes | | | | |
| `flag` | integer | Yes | | | | Parallel status, Appendix 5 |
| `gwDeviceType`, `gwDeviceModel` | integer | Yes | | | | Gateway, Appendix 4 |
| `gwDeviceModelName` | string | Yes | | | | |
| `deviceType` | integer | | Yes | | | Battery material: `0` lead-acid, `1` lithium |
| `softwareVersion`, `hardwareVersion` | string | | Yes | | | |
| `ratedCapacity` | string | | Yes | | | Wh for `businessType=1`, kWh for `businessType=4` |
| `singleThreePhase` | string | | | | Yes | `0` single-phase, `1` three-phase |

The inverter example also shows `gwSoftwareVersion`, `runStatus` and `plantName`, which the field table does not describe.

### Plant energy totals
`GET /openapi/v2/plant/realtime_data` with `plantId` (long, required) and `businessType` (required).

`plantLocalTime` (example `2025-04-01 14:52:51`), and in kWh: `dailyYield`, `totalYield`, `dailyCharged`, `totalCharged`, `dailyDischarged`, `totalDischarged`, `dailyImported`, `totalImported`, `dailyExported`, `totalExported`. Also `dailyEarnings`, `totalEarnings` in the plant's currency. This call has **no live power values**; those come from the device call below.

### Device live data
`GET /openapi/v2/device/realtime_data`

| Parameter | Required | Notes |
|---|---|---|
| `snList` | Yes | 1 to 10 serial numbers, separated by commas |
| `deviceType` | Yes | Appendix 3 |
| `businessType` | Yes | |
| `requestSnType` | No | Only with `deviceType=2`. `1`: `snList` holds inverter serials and all their batteries are returned. `2` or absent: `snList` holds battery serials |

`result` is a list. **Any field can be `null`** (the examples show null `deviceStatus`, `dataTime` and `MPPTTotalInputPower`). Power is in W for `businessType=1` and kW for `businessType=4`.

| Device | Field | Meaning |
|---|---|---|
| All | `plantLocalTime`, `dataTime` | Reporting time, plant local and UTC |
| Inverter, battery | `deviceStatus` | Appendix 6 |
| Inverter | `MPPTTotalInputPower` | Total PV input power. If null, add the `mpptMap` powers |
| Inverter | `mpptMap` | `mppt1Power`..`mpptNPower`, plus `Voltage` and `Current` |
| Inverter | `pvMap` | `pv1Power`..`pvNPower`, plus `Voltage` and `Current` |
| Inverter | `totalActivePower` | AC power. **Positive: discharge (output). Negative: charge (input)** |
| Inverter | `gridPower` | Meter 1. **Positive: export. Negative: import** |
| Inverter | `gridPowerM2` | Meter 2, same signs |
| Inverter | `dailyYield`, `totalYield` | PV yield, kWh |
| Inverter | `inverterTemperature` | °C |
| Inverter | `acVoltage1..3`, `acCurrent1..3`, `acFrequency1..3`, `gridFrequency` | Grid side, V, A and Hz. `gridFrequency` can be null, then use `acFrequency1` |
| Inverter | `epsl1Voltage..3`, `epsl1Current..3` | Backup output, V and A. Live names are `EPSL1Voltage` and so on |
| Battery | `batterySOC` | % |
| Battery | `chargeDischargePower` | **Positive: charging. Negative: discharging.** Documented as W with no kW variant |
| Battery | `batteryRemainings` | kWh |
| Battery | `batterySOH`, `batteryTemperature` | SOH (unit not stated, live value fits %), °C |
| Battery | `batteryVoltage`, `batteryCurrent`, `batteryCycleTimes` | V, A, count. The sign of the current is not documented |
| Meter | `totalActivePower` | **Positive: export. Negative: import** |

If there is no meter serial number, or a CT is used, take meter data from the inverter call.

**Home load is not a documented live field.** The app calculates it and labels it as calculated:

| Inverter state | Load | Evidence |
|---|---|---|
| `deviceStatus` 107 or 139, EPS (off-grid) | Sum of the EPS L1 to L3 active power | Checked live, see below |
| Normal states (see Operating mode) | `totalActivePower - gridPower`; if `totalActivePower` is null, sum of `acPower1..3` minus `gridPower` | Checked against three past on-grid days: 0.96 to 0.99 of SolaX's daily load |

If the inputs are null, show the load as unavailable, never as 0.

**EPS field names:** the live API returns `EPSL1ActivePower`. The documentation's table says `epsl1ActivePower`. Accept both. The PV string names in `mpptMap` differ the same way: `MPPT1Power` live, `mppt1Power` in the documentation.

### Device history
`GET /openapi/v2/device/history_data`

Same parameters as live data, plus `startTime` and `endTime` (13-digit UTC milliseconds, at most **12 hours** apart, within one year) and `timeInterval` (5, 10, 15, 30 or 60 minutes). Same fields as live data. A full day needs two calls.

### Plant statistics
`POST /openapi/v2/plant/energy/get_stat_data`, JSON body: `plantId`, `dateType`, `date`, `businessType` (all required).

| `dateType` | `date` | Returns |
|---|---|---|
| `1` | `2025` | One entry per month |
| `2` | `2025-09` | One entry per day |

`result.plantEnergyStatDataList[]`: `date`, and in kWh `pvGeneration`, `inverterACOutputEnergy`, `exportEnergy`, `importEnergy`, `loadConsumption`, `batteryCharged`, `batteryDischarged`; also `earnings`. Currency is in `result.currencyCode`.

### Appendix 1: response codes

| Code | Meaning | App state |
|---|---|---|
| 10000 | Success | |
| 10001, 10200 | Operation failed / abnormal | Error |
| 11500 | System busy, try later | Error, retry later |
| 10400 | Request not authenticated | Authentication |
| 10401 | Username or password incorrect | Authentication |
| 10402 | Access token check failed | Refresh the token once, then authentication |
| 10403 | Interface has no access rights | Permission |
| 10404 | Callback address not configured | Not used |
| 10405 | Number of API calls used up | Rate limit |
| 10406 | API call rate limit reached, try later | Rate limit |
| 10500, 10505, 10506 | No device permission / device / plant unauthorized | Permission |

### Appendix 2: `plantState`
Residential: `0` connecting, `1` offline, above `1` online. Commercial: `0` offline, `1` normal, `2` failure, `3` warning, `4` connecting.

### Appendix 3: `deviceType`
`1` inverter, `2` battery, `3` meter, `4` EV charger, `100` EMS.

### Appendix 5: `flag`
Residential: `0` not in parallel, `1` master, `2` to `4` slaves.

### Appendix 6: `deviceStatus`
Residential battery: `0` idle, `1` working. Inverter values are in Appendix 6 of the SolaX documentation: 100 waiting, 101 self-check, 102 normal, 103 fault, 104 permanent fault, 105 update, 106 EPS check, 107 EPS (off-grid), 109 idle, 110 standby, and others.

### Terms
"Reverse engineering or unauthorized data collection through the API is prohibited."

## Operating mode
The app was checked on a hybrid system that runs off-grid (EPS). It detects the mode from the inverter `deviceStatus` on every refresh. There is no setting for it.

| `deviceStatus` | Mode shown | Load |
|---|---|---|
| 107, 139 | Off-grid (EPS) | Sum of EPS power |
| 106 | Checking EPS | Unavailable while switching |
| 102, 130 to 138, 141 to 147, 150 to 155, 160, 174 to 177, 1301 to 1309 | Normal | On-grid calculation |
| Any other or null | The official status name, or "Unknown" | Unavailable |

The grouping is this app's reading of the names in Appendix 6. 102 and 107 have been seen. Loads on the EPS output while on-grid are untested.

## Checked against the live API
Read-only calls on one residential hybrid inverter. Other models may differ.

- The token response gives `token_type` as `Bearer`. Do not copy it into the header, which needs lowercase `bearer`.
- Wrong credentials on the token call return HTTP 200 with code 10400 and a null `result`. A bad token on a data call returns HTTP 200 with code 10402.
- **The 10402 `message` repeats the rejected token.** Never log, store or display `message`.
- `plantTimeZone` is not an IANA name. Use `plantLocalTime` for display and `dataTime` (UTC) for age.
- A battery can report `onlineStatus` 0 and still return live data. Do not show it as offline on that basis alone.
- `totalActivePower` was null in live and history data, on-grid and off-grid. Use the sum of `acPower1..3` instead.
- **Signs:** positive battery power is charging. Negative `gridPower` is import. Export has not been checked.
- PV energy added up from history matches SolaX's daily PV total closely, and MPPT power matches voltage times current.
- Off-grid, `PV - battery` is more than the EPS output, so the energy balance is not the load.
- **`loadConsumption` in the plant statistics does not count off-grid use.** Off-grid load charts must use EPS power from history.
- History has one point every five minutes and starts at 00:00:00 plant time when `startTime` is local midnight. Inverter and battery rows share the same minutes.
- Statistics rows are dated `yyyy-MM-dd` for a month and `yyyy-MM` for a year.
- A live reading changes about every five minutes and can be a little older than that.
- **EPS voltage and current** are documented, but were null in live and history data. EPS power is sent.
- `acVoltage1`, `acCurrent1`, `acPower1` and `acFrequency1` are present while on-grid. `gridFrequency` was always null.
- `/device/data/realtime`, which includes alarms, returned HTTP 500.

### Not in the API
- **Charging and discharging current limits, highest and lowest cell temperature.** The SolaX app shows them.
- **Work mode** has no field of its own. It is known only when `deviceStatus` names one (131 to 135, 150 to 155, 174, 175, 130, 1301 to 1309). An inverter can report plain 102 instead.
- **Priority (Self Use, Battery First, Load First), charge source and Back to Grid SOC** have no field to read for a residential inverter. The user enters them in the app.
- **Energy flow paths.** The app splits the four totals in the documented Self Use order: load, then battery, then grid.
## Not used by this app
The authorization-code login (`/openapi/auth/oauth/authorize`, redirect URL, `refresh_token`, 86399-second token) lets *other* SolaX users authorise a third-party app. Each user reads their own plants with their own application, so this app uses `client_credentials` and needs no redirect URL.

## Still unknown
- The numeric rate limits and quotas are not in the documentation. The app refreshes every 5 minutes by default and backs off on 10405 and 10406.
- Whether a new token cancels the previous one. The app keeps one token and shares one refresh, so either behaviour is safe. A token stopped working before its 30 days were over once. A newer token may have replaced it, but that is not confirmed.
