# SolaX Monitor

An Android app that shows live and historical data from a residential SolaX solar system. It uses the official SolaX Developer Platform. It only reads data and has no commands that control the inverter or battery.

**This is an unofficial app. It is not made, checked or supported by SolaX Power.** It needs Android 14 or later.

**New here? Start with the [user guide](docs/user-guide.md).** It covers the SolaX developer application, installing the app and every screen.

**Tested only on:** a SolaX X1-Lite-LV series inverter, a SolaX Triple Power battery (314 Ah, 16 kWh, 51.2 V) and a Samsung A52 with Android 14 (One UI 6.1).

- [What it does](#what-it-does)
- [What you need from SolaX](#what-you-need-from-solax)
- [Install the app](#install-the-app)
- [Move from the test version to the final version](#move-from-the-test-version-to-the-final-version)
- [Keep, back up or delete your credentials](#keep-back-up-or-delete-your-credentials)
- [Security](#security)
- [Set up the PC](#set-up-the-pc)
- [Build](#build)
- [Private data and Git](#private-data-and-git)
- [Troubleshooting](#troubleshooting)

## What it does

| Screen | Shows |
|---|---|
| Dashboard | Time, mode and work mode, a moving diagram of the energy flow, and daily energy |
| Details | Tap an icon in the diagram: MPPT, AC and EPS voltage, current and power, battery condition, grid values and energy totals |
| History | Day, month and year charts |
| Settings | Energy flow and inverter, connection test, plant and inverter, credentials, backup, audit log |
| Widgets | Large, medium and small |

- **Mode:** the app reads the inverter status and shows **Off-grid (EPS)** or **Normal** by itself.
- **Energy flow:** light moves from each source to where the power goes, and faster when there is more power. SolaX gets a new reading only about every 5 minutes, so in between the light keeps moving with the last one. It stops when the reading is too old.
- **Flow paths are calculated.** SolaX sends totals for solar, battery, grid and home, not which part went where. The app splits them using the priority you choose.
- **Load** and **Home used** are calculated, because SolaX does not provide them for off-grid use.
- **Not available from SolaX's developer API:** battery charging and discharging limits, and highest and lowest cell temperature. This inverter also does not send EPS voltage and current. The work mode shows only when the inverter status includes it. The SolaX app shows these values.
- **Your inverter settings:** SolaX does not send the priority, charge source or Back to Grid SOC. You can enter them and the work mode in **Settings > Energy flow and inverter**. They stay in this app and never change the inverter. Update them there if you change the inverter.
- **Refresh:** every 5 minutes while the dashboard is open, and about every 15 minutes for widgets. When a new reading is due, the dashboard also looks for it every 10, 20 or 30 seconds, as set in **Settings > Energy flow and inverter**. Battery saving can delay the widgets. If SolaX reports that its request limit is reached, the app pauses before trying again.
- **Not checked yet:** grid export, the live change from off-grid to normal, and other inverter models.

## What you need from SolaX

Every user creates their own application in the [SolaX developer portal](https://developer.solaxcloud.com). Never use or share somebody else's Client Secret.

| Value | Needed | Why |
|---|---|---|
| API Call URL | Yes | The SolaX server of your account. On the **My account** page |
| Client ID | Yes | Identifies your application |
| Client Secret | Yes | The password of your application |
| Plant name | Optional | Opens the right plant when the account has several |
| Device serial number | No | The app reads the inverter list from SolaX |
| Registration number | No | It belongs to the communication dongle, and no call in this app uses it |
| App Code | No | No SolaX call that this app uses asks for it |
| Callback Address, OAuth2 redirect URL | No | Only for apps where other SolaX users sign in with their own account |

**For installers:** the app lists the residential plants that your application can read. SolaX leaves out plants that are only shared with you. Commercial and industrial plants are not supported.

## Install the app

1. Connect the phone by USB and choose **Transferring files**.
2. Copy the APK from the `dist` folder to the phone's **Download** folder.
3. On the phone, open **My Files > Downloads** and tap the APK.
4. If Android asks, allow the file app to install unknown apps. You can turn this off again afterwards.
5. Open the app, enter the three values, type the plant name if you have several plants, and tap **Connect**. If you have a backup file, tap **Restore from backup file** instead.

To add a widget, touch and hold an empty part of the home screen, tap **Widgets** and find **SolaX Monitor**.

**Updating:** install the new APK over the old one. Do not uninstall first. Your credentials stay.

## Move from the test version to the final version

Files ending in `-debug.apk` are test versions. The final version is a separate app, so both can be installed at once.

1. In the test version, open **Settings > Back up credentials** and save the file.
2. Install the final version, then tap **Restore from backup file**.
3. Check that the dashboard loads.
4. In the test version, tap **Settings > Remove credentials**.
5. Uninstall the test version and leave **Keep app data** unticked.
6. Add the widgets again from the final version.

Do not skip steps 4 and 5. Data in a test version is easier to read from a connected computer.

## Keep, back up or delete your credentials

| You want to | Do this |
|---|---|
| Keep them when uninstalling | Uninstall from **Android Settings > Apps** and tick **Keep app data** |
| Delete them when uninstalling | Leave **Keep app data** unticked |
| Delete them but keep the app | **Settings > Remove credentials** |
| Move to another phone | **Settings > Back up credentials**, then restore the file on the new phone |

After you reinstall with kept data, the app asks whether to use the saved credentials, enter new details or delete the saved ones. It does not contact SolaX until you choose.

The backup file is encrypted with your password, which must have at least 12 characters. **If you forget the password, the file cannot be opened.** Making a backup needs your fingerprint or screen lock.

**If the phone is lost:** replace the Client Secret in the SolaX developer portal. Uninstalling the app does not cancel the secret or an access token, which lasts up to 30 days.

## Security

- The credentials and token are encrypted with a key held in the Android Keystore. They are sent only to SolaX, over HTTPS.
- They are never built into the APK, written to a log or included in Google or Samsung backups.
- The audit log stores the time, event type and result, up to 1,000 entries. It never stores credentials, tokens or plant details. Clearing it leaves one entry that records the clearing.

**Why there is no backend server:** SolaX sign-in needs the Client Secret, which should not normally be in a mobile app. That is acceptable here because no secret comes with the app: each user types in the secret of their own application, and it stays on their phone. Never build a secret into the APK, and never hand out one application for several people. That would need a server to hold the secret.

**Accepted risks**
- Someone who fully controls the unlocked phone could use the app's access.
- The last reading and plant selection are stored without extra encryption, inside the app's private storage.
- Widgets show energy values on the home screen.
- The app relies on Android's normal certificate checks and does not pin SolaX's certificate. Pinning would stop the app working whenever SolaX changed it.
- A password manager may offer to save the backup password.

## Set up the PC

Android Studio is not needed. VS Code and these tools are enough:

| Tool | Install |
|---|---|
| PowerShell 7 | `winget install --id Microsoft.PowerShell -e` |
| JDK 17 | `winget install --id EclipseAdoptium.Temurin.17.JDK -e` |
| Gitleaks | `winget install --id Gitleaks.Gitleaks -e` |
| OSV-Scanner | `winget install --id Google.OSVScanner -e` |
| Kotlin for VS Code | Extensions view: the Kotlin extension published by JetBrains |

For the Android SDK, download **Command line tools only** from <https://developer.android.com/studio>. Extract it so that `sdkmanager.bat` is in `%LOCALAPPDATA%\Android\Sdk\cmdline-tools\latest\bin`. Then run in PowerShell 7:

```powershell
$env:JAVA_HOME = (Get-ChildItem "$env:ProgramFiles\Eclipse Adoptium" -Directory -Filter 'jdk-17*' | Select-Object -Last 1).FullName
& "$env:LOCALAPPDATA\Android\Sdk\cmdline-tools\latest\bin\sdkmanager.bat" "platform-tools" "platforms;android-37.2" "build-tools;37.0.0"
```

`scripts\test-live-api.ps1` is an optional developer check against the real account. It reads the `Solax_*` Windows user variables in memory and hides their values. The app itself does not use them.

## Build

Run these in the project folder, in a PowerShell 7 terminal.

### Test version

```powershell
.\scripts\build.ps1 testDebugUnitTest assembleDebug
```

The APK is `app\build\outputs\apk\debug\app-debug.apk`.

### Final version

1. **Create the signing key, once only.**
   ```powershell
   .\scripts\new-release-key.ps1
   ```
   Choose a strong password. The key is saved in `Documents\SolaX Monitor key`, outside this project.
2. **Scan for leaked secrets and vulnerable libraries.**
   ```powershell
   .\scripts\scan.ps1
   ```
3. **Test, build, sign and check the signature.**
   ```powershell
   .\scripts\release.ps1
   ```
   Enter the key password when asked. The signed APK is saved in `dist`.

For each new version, first raise `versionCode` and `versionName` in `app\build.gradle.kts`.

### Protect the signing key

- Copy `solax-monitor.jks` to a USB drive and keep the password in a password manager.
- Never send either one to anybody or put them in this project.
- Without both, you cannot update the installed app. You would have to uninstall it and install a newly signed one.

### Check a signature again

```powershell
$env:JAVA_HOME = (Get-ChildItem "$env:ProgramFiles\Eclipse Adoptium" -Directory -Filter 'jdk-17*' | Select-Object -Last 1).FullName
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\37.0.0\apksigner.bat" verify --print-certs .\dist\SolaxMonitor-1.0.0.apk
```

The SHA-256 certificate digest must be the same for every version you release.

## Private data and Git

`.gitignore` leaves out everything that is not listed in it. New files are accepted without a change to that list only in `app/src`. Before each commit, `scripts\check-private.ps1` looks for secrets and for the values of the `Solax_*` Windows user variables, and stops the commit if it finds any. It also refuses files that are not plain text, because it cannot look inside them. No check finds everything, so read your changes too. Turn it on once after cloning. It needs PowerShell 7 and Gitleaks:

```powershell
git config core.hooksPath .githooks
# Only if you have not set the Solax_* variables:
git config solax.noPrivateValues true
```

The SolaX endpoints, fields, units and signs are in [docs/solax/api-spec.md](docs/solax/api-spec.md).
## License

[MIT](LICENSE). "SolaX" belongs to its owner and is used only to say which systems the app works with.

## Troubleshooting

### On the phone

| Problem | What to do |
|---|---|
| "SolaX did not accept the credentials" | Check the Client ID and Client Secret for missing characters or spaces |
| "Could not reach SolaX" | Check the internet connection, then the API Call URL |
| "SolaX refused access" | In the developer portal, check that the application is authorized for your plant |
| "The SolaX request limit has been reached" | Wait. The app pauses by itself and then continues |
| The values look old | Check the time on the dashboard. The inverter may not have sent newer data to SolaX |
| The light in the energy flow does not move | Check that **Live energy flow** is on, that the reading is recent, and that animations are not removed in the phone's Accessibility settings |
| A widget is not updating | Tap its refresh button. In **Android Settings > Apps > SolaX Monitor > Battery**, choose **Unrestricted** |
| "App not installed" | The APK was signed with a different key. Make a credential backup before uninstalling the old version |
| "Set up a screen lock on this phone first" | Backups need a PIN, pattern, password or fingerprint on the phone |
| **Keep app data** does not appear | Uninstall from **Android Settings > Apps**, not from the home screen |

### On the PC

| Problem | What to do |
|---|---|
| "Running scripts is disabled on this system" | Run `Set-ExecutionPolicy -Scope Process Bypass`. It applies only to that terminal |
| "JDK 17 not found" or "Android SDK not found" | Follow [Set up the PC](#set-up-the-pc) |
| The build is very slow or runs out of memory | Close other programs and run one build at a time |
| "No signing key found" | Run `.\scripts\new-release-key.ps1`, or copy the key back from your USB drive |
| USB debugging does not see the phone | It is not needed. Copy the APK to the phone instead |
