<#
Read-only check of docs/solax/api-spec.md against a real SolaX account.
Reads the Solax_* Windows user variables in memory. Prints codes, counts and yes/no checks only:
never credentials, tokens, names, serial numbers or readings.

Note: this requests a new access token, which may sign the phone app out until it refreshes.
#>
$ErrorActionPreference = 'Stop'
function Get-Var([string]$Name) {
    $v = [Environment]::GetEnvironmentVariable($Name, 'User')
    if ([string]::IsNullOrWhiteSpace($v)) { throw "$Name is not set." }
    $v.Trim()
}
$base = Get-Var 'Solax_APICall'
if ($base -notmatch '^https?://') { $base = "https://$base" }
$uri = [uri]$base
if ($uri.Scheme -ne 'https' -or $uri.Host -notmatch '(^|\.)solaxcloud\.com$') { throw 'Solax_APICall must be an https address on solaxcloud.com.' }
$root = "https://$($uri.Host)"
'API host: valid'

function Invoke-Solax([string]$Label, [string]$Path, [hashtable]$Query, $Body) {
    $url = "$root$Path"
    if ($Query) { $url += '?' + (($Query.GetEnumerator() | ForEach-Object { "$($_.Key)=$([uri]::EscapeDataString("$($_.Value)"))" }) -join '&') }
    $req = @{ Uri = $url; Headers = @{ Authorization = "bearer $script:token" }; TimeoutSec = 30; MaximumRedirection = 0; SkipHeaderValidation = $true; SkipHttpErrorCheck = $true; StatusCodeVariable = 'http' }
    if ($Body) { $req.Method = 'POST'; $req.ContentType = 'application/json'; $req.Body = ($Body | ConvertTo-Json) }
    try { $r = Invoke-RestMethod @req } catch { Write-Host "${Label}: request failed ($($_.Exception.GetType().Name))"; return }
    Write-Host ('{0}: HTTP {1}, code {2}' -f $Label, $http, $r.code)
    if ($r.code -eq 10000) { $r.result }
}
function Get-Present($Obj, [string[]]$Names) { ($Names | ForEach-Object { '{0}={1}' -f $_, ($null -ne $Obj.$_ ? 'yes' : 'null') }) -join ', ' }
function Get-Sign($V) { if ($null -eq $V) { 'null' } elseif ($V -gt 0) { 'positive' } elseif ($V -lt 0) { 'negative' } else { 'zero' } }

$form = @{ client_id = Get-Var 'Solax_ClientID';client_secret = Get-Var 'Solax_ClientSecret'; grant_type = 'client_credentials' }
try { $t = Invoke-RestMethod -Method Post -Uri "$root/openapi/auth/oauth/token" -Body $form -ContentType 'application/x-www-form-urlencoded' -TimeoutSec 30 -MaximumRedirection 0 -SkipHttpErrorCheck -StatusCodeVariable http }
catch { throw "Token request failed: $($_.Exception.GetType().Name)" }
"Token: HTTP $http, code $($t.code), received: $([bool]$t.result.access_token), type: $($t.result.token_type), days: $([math]::Round($t.result.expires_in / 86400, 1))"
if (-not $t.result.access_token) { return }
$script:token = $t.result.access_token

foreach ($bt in 1, 4) {
    $plants = @((Invoke-Solax "Plants (businessType=$bt)" '/openapi/v2/plant/page_plant_info' @{ businessType = $bt }).records)
    if ($plants.Count) { break }
}
if (-not $plants.Count) { 'No plants returned.'; return }
"  plants: $($plants.Count), state: $($plants[0].plantState), time zone in IANA form: $($plants[0].plantTimeZone -match '^\w+/\w+')"
$plantId = $plants[0].plantId

$rt = Invoke-Solax 'Plant totals' '/openapi/v2/plant/realtime_data' @{ plantId = $plantId; businessType = $bt }
"  $(Get-Present $rt @('plantLocalTime','dailyYield','totalYield','dailyImported','dailyExported','dailyCharged','dailyDischarged'))"

$dev = @{}
foreach ($d in @(@(1, 'Inverters'), @(2, 'Batteries'), @(3, 'Meters'))) {
    $dev[$d[0]] = @((Invoke-Solax $d[1] '/openapi/v2/device/page_device_info' @{ plantId = $plantId; deviceType = $d[0]; businessType = $bt }).records | Where-Object { $_ })
    "  count: $($dev[$d[0]].Count), online: $(@($dev[$d[0]] | Where-Object onlineStatus -eq 1).Count)"
}
if (-not $dev[1].Count) { 'No inverter returned.'; return }
"  Solax_DeviceSN matches an inverter: $($dev[1].deviceSn -contains [Environment]::GetEnvironmentVariable('Solax_DeviceSN', 'User'))"
$sn = ($dev[1].deviceSn | Select-Object -First 10) -join ','

$inv = @(Invoke-Solax 'Inverter live' '/openapi/v2/device/realtime_data' @{ snList = $sn; deviceType = 1; businessType = $bt })[0]
"  $(Get-Present $inv @('deviceStatus','dataTime','plantLocalTime','MPPTTotalInputPower','mpptMap','pvMap','totalActivePower','gridPower','dailyYield','totalYield'))"
"  status code: $($inv.deviceStatus)"
$bat = @(Invoke-Solax 'Battery live (by inverter)' '/openapi/v2/device/realtime_data' @{ snList = $sn; deviceType = 2; requestSnType = 1; businessType = $bt })[0]
"  $(Get-Present $bat @('deviceStatus','batterySOC','chargeDischargePower','batteryRemainings','batterySOH','batteryTemperature'))"

$mppt = ($inv.mpptMap.PSObject.Properties | Where-Object Name -match 'Power$' | Measure-Object Value -Sum).Sum
$pvs = ($inv.pvMap.PSObject.Properties | Where-Object Name -match 'Power$' | Measure-Object Value -Sum).Sum
$pv = $inv.MPPTTotalInputPower ?? ($mppt ? $mppt : $pvs)
"Signs: PV $(Get-Sign $pv), AC $(Get-Sign $inv.totalActivePower), grid $(Get-Sign $inv.gridPower), battery $(Get-Sign $bat.chargeDischargePower)"
"PV sources agree: total/mppt=$([math]::Abs(($inv.MPPTTotalInputPower ?? 0) - $mppt) -lt 50), total/pv=$([math]::Abs(($inv.MPPTTotalInputPower ?? 0) - $pvs) -lt 50)"
"Derived load is not negative: $(($inv.totalActivePower - $inv.gridPower) -ge 0)"
$scale = [math]::Max(200, 0.15 * [math]::Max([math]::Abs($pv), [math]::Abs($inv.totalActivePower)))
"Balance PV - battery = AC (within 15% or 200 W): $([math]::Abs($pv - $bat.chargeDischargePower - $inv.totalActivePower) -le $scale)"

$now = [DateTimeOffset]::UtcNow
$h = @(Invoke-Solax 'Inverter history (12 h, 30 min)' '/openapi/v2/device/history_data' @{ snList = $dev[1][0].deviceSn; deviceType = 1; businessType = $bt; timeInterval = 30; startTime = $now.AddHours(-12).ToUnixTimeMilliseconds(); endTime = $now.ToUnixTimeMilliseconds() } | Where-Object { $_ })
"  points: $($h.Count); $(if ($h.Count) { Get-Present $h[0] @('dataTime','plantLocalTime','MPPTTotalInputPower','mpptMap','totalActivePower','gridPower') })"
$s = Invoke-Solax 'Monthly statistics' '/openapi/v2/plant/energy/get_stat_data' $null @{ plantId = $plantId; dateType = 2; date = (Get-Date -Format 'yyyy-MM'); businessType = $bt }
"  days: $(@($s.plantEnergyStatDataList).Count); $(Get-Present (@($s.plantEnergyStatDataList)[0]) @('date','pvGeneration','loadConsumption','importEnergy','exportEnergy'))"
