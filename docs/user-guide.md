# SolaX Monitor: user guide

From a new SolaX developer application to reading your first dashboard. No programming needed.

> **Tested only on:**
> - **Inverter:** SolaX X1-Lite-LV series
> - **Battery:** SolaX Triple Power, 314 Ah, 16 kWh, 51.2 V
> - **Phone:** Samsung A52 with Android 14 (One UI 6.1)
>
> The system was running off-grid (EPS). Other SolaX inverters, batteries and phones may show different or missing values. Exporting to the grid has not been tested.

> **Unofficial app.** It is not made, checked or supported by SolaX Power. It only reads data and cannot change your inverter.

| Step | What you do | Where |
|---|---|---|
| [1](#1-create-a-solax-developer-application) | Create a SolaX developer application | Computer browser |
| [2](#2-install-the-app) | Install the app | Phone |
| [3](#3-open-the-app-and-connect) | Enter your three values and connect | Phone |
| [4](#4-look-around-the-app) | Look around the app | Phone |
| [5](#5-keep-your-credentials-safe) | Make a backup | Phone |

---

## 1. Create a SolaX developer application

This gives you the **three values** the app needs. Each person creates their own.

### 1.1 Sign up or log in

1. Open <https://developer.solaxcloud.com> in a browser.
2. Log in with your **SolaXCloud account**. It is the same user name or email and password as in the SolaX app.
3. **No account yet?** Choose **Register** on the login page and follow the steps.
4. **"Your account is not activated"?** Choose **Go to SolaXCloud**, activate the account there, then come back.

### 1.2 Create the application

1. Open **Application**.
2. Choose **Create Application**.
3. Fill in the form:

   | Field | Required | What to enter |
   |---|---|---|
   | App Name | Yes | Any name, up to 50 characters. For example `My solar monitor` |
   | Description | No | Leave empty, or a short note |
   | E-mail | Yes | Your email. SolaX uses it for messages about the application |
   | Callback Address | No | **Leave empty** |
   | OAuth2 redirect url | No | **Leave empty** |

4. Save the form.

### 1.3 Give it permission to read

1. In your application, open **Service API**.
2. Choose **Authorize** for these two services:
   - **Data Monitoring Service**: live and past values
   - **Information Access Service**: your plants and devices

The app does not use any other service.

### 1.4 Copy the three values

| Value | Where to find it |
|---|---|
| **Client ID** | Your application, **Authorization** |
| **Client Secret** | Your application, **Authorization** |
| **API Call URL** | **My account**, at the top right. It starts with `https://` and ends in `solaxcloud.com` |

> **Treat the Client Secret like a password.** Do not post it, send it in a chat or show it in a screenshot. If somebody sees it, refresh the key under **Authorization**. The old one stops working, and you enter the new one in the app.

You do **not** need the App Code, device serial number or registration number.

*SolaX may change its portal. The names above were read from it in December 2026.*

---

## 2. Install the app

You need Android 14 or later.

1. On your phone, open the **Releases** page of this project and download the file ending in `.apk`.
2. Tap the downloaded file.
3. If Android asks, allow your browser or file app to **install unknown apps**. You can turn this off again afterwards.
4. Tap **Install**, then **Open**.

**Updating later:** install the new file over the old app. Do not uninstall first, and your credentials stay.

---

## 3. Open the app and connect

The first screen is **Connect to SolaX**.

1. Enter the **API Call URL**, **Client ID** and **Client Secret**.
2. **Plant name (optional):** type it if your account has several plants. Write it as the SolaX app shows it.
3. Tap **Connect**.

What happens next:

| You see | What to do |
|---|---|
| The dashboard | Done |
| **Choose the plant and inverter to show** | Tap **Choose inverter**, then pick the plant and the inverter |
| SolaX did not accept the credentials | Check the Client ID and Client Secret for missing characters |
| SolaX refused access | Check step 1.3 |
| Could not reach SolaX | Check the internet connection, then the API Call URL |

---

## 4. Look around the app

Three buttons at the bottom open **Dashboard**, **History** and **Settings**.

### Dashboard: what is happening now

<img src="images/dashboard.svg" width="300" alt="Drawing of the dashboard: Solar PV sends power to the battery and the home, and the grid is off">

*A drawing with invented values.*

- **At the top:** time of the reading, inverter mode and work mode.
- **In the middle:** Solar PV, Battery, Grid and Home load. Light moves from where the power comes from to where it goes, and faster when there is more power.
- **Power flow now:** the same paths in words and watts.
- **Refresh:** asks SolaX for the latest values.
- **Daily energy:** solar produced, home used, battery charged and discharged, grid imported and exported.

SolaX gets a new reading only about **every 5 minutes**. In between, the light keeps moving with the last reading.

### Details: tap a tile

| Tile | Shows |
|---|---|
| **Solar PV** | Total capacity, voltage, current and power of each MPPT input, energy today and in total |
| **Battery** | Charge level, remaining energy, temperature, voltage, current, power, health and charge cycles |
| **Grid** | Import or export, voltage, frequency, energy today and in total |
| **Home load** | Power now and energy used today |
| **Inverter** | Status, work mode, AC and EPS values |

A dash (**—**) means SolaX did not send that value.

### History: past days, months and years

1. Choose **Day**, **Month** or **Year**.
2. Use the arrows to go back or forward.
3. Choose what to draw: for example PV, Load, Battery or Grid.
4. Tap the chart to see exact values.

### Settings

| Item | What it is for |
|---|---|
| **Energy flow and inverter** | Turn the moving light on or off, and choose how often to look for a new reading: 10, 20 or 30 seconds. You can also note your work mode, priority, charge source and Back to grid SOC |
| **Test connection** | Checks your credentials and counts your plants |
| **Plant and inverter** | Shows another plant or inverter |
| **Replace credentials** | Enters new values |
| **Back up credentials** | Saves them in a file with a password |
| **Remove credentials** | Deletes them from the phone |
| **Audit log** | Lists sign-ins, changes and errors. It never holds passwords or plant details |

The inverter notes change only what the app shows. **They never change your inverter.**

### Widgets: values on your home screen

1. Touch and hold an empty part of the home screen.
2. Tap **Widgets** and find **SolaX Monitor**.
3. Drag the large, medium or small widget to the screen.

Widgets update about every 15 minutes. Tap the round refresh button to update one now.

---

## 5. Keep your credentials safe

1. Open **Settings > Back up credentials**.
2. Choose a password of at least 12 characters. **If you forget it, the file cannot be opened.**
3. Save the file.

On a new phone, install the app and tap **Restore from backup file**.

---

## Words used in the app

| Word | Meaning |
|---|---|
| **PV** | Solar panels |
| **MPPT** | One solar input of the inverter |
| **SOC** | How full the battery is, in percent |
| **EPS / Off-grid** | The home runs from solar and battery, without the grid |
| **Import / Export** | Taking power from the grid / sending power to it |
| **W, kW** | Power at this moment |
| **kWh** | Energy over time |

## Good to know

- **Installers:** the app lists the residential plants your application can read. SolaX leaves out plants that are only shared with you. Commercial plants are not supported.
- **Request limits:** the portal's **Package** page shows how many calls your account may make. If the limit is reached, the app pauses and continues by itself.
- **Not available from SolaX for outside apps:** battery charging and discharging limits, and the highest and lowest cell temperature.

More help: [troubleshooting](../README.md#troubleshooting).
