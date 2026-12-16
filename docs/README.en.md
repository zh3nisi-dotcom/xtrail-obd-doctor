# X-Trail OBD Doctor — description (English)

🌐 [Русский](README.ru.md) · [English](README.en.md) · [Қазақша](README.kk.md)

Terms and their translations — [glossary](GLOSSARY.md).


An Android app for the **Nissan X-Trail T32 2.5** (QR25DE engine, CVT) and a Bluetooth **ELM327** adapter.
It logs engine data over OBD-II and helps find the causes of high fuel consumption.
On the phone it is called **"OBD Doctor"**. The interface is dark and available in three languages: English (default), Russian and Kazakh — change the language in Settings.

> The app's conclusions point to where to look; they are not a final diagnosis. Thresholds are approximate.

## Installation

1. Download the latest APK from the [`releases/`](../releases/) folder.
2. Open the file on the phone and allow installs from this source (Android 8.0+).
3. New versions install over old ones — logs and settings are kept.

Requires an ELM327 adapter using **classic Bluetooth** (Bluetooth LE adapters are not supported).

## How to record a useful log

1. Pair the ELM327 in the phone's Bluetooth settings (PIN is usually 1234 or 0000).
2. In the app: "Choose adapter" → "Connect and start recording".
3. Ideally start with a **cold engine** (parked 6+ hours) and drive **25–40 minutes**, including a stretch at 60–80 km/h.
4. The screen stays on while recording — keep the phone charging.
5. After recording, open "Analysis"; the CSV file can be sent via "Share".

## Settings

The ⚙ icon at the top of every screen opens "Settings". The bottom bar switches between Record · Analysis · Modules.

| Setting | What it does |
|---|---|
| App language | English (default), Русский, Қазақша |
| ELM327 adapter | choose the paired adapter |
| Polling mode | "Fuel" — only the parameters needed for fuel and cooling analysis, updated more often; "Full" — all ~30 parameters |
| Correction factor | adjusts the fuel calculation using a full-tank-to-full-tank test (0.5–2.0) |
| Keep screen on while recording | on/off |
| Demo log, delete all logs | data management |
| About | version and GitHub link |

## What is analysed

| Area | What is checked |
|---|---|
| Consumption | average consumption, share of idling, driving style |
| Mixture | STFT/LTFT fuel trims, AF-sensor lambda (median), open loop, EVAP purge |
| Air | MAF at idle, intake air temperature versus outside |
| Ignition | timing advance under load (signs of knock) |
| CVT | engine speed at steady road speeds |
| Cooling system | warm-up, thermostat opening, regulation, overheating, cooling down at speed |
| Fault codes | engine codes and a scanner for all modules (read-only) |

### How the thermostat is assessed

OBD has no radiator-temperature sensor, so the thermostat state is inferred from the engine coolant temperature (ECT):

- **Small circuit** (thermostat closed): coolant flows only through the engine and heater; ECT rises.
- **Opening:** the rise stops. The standard QR25DE thermostat starts to open at **≈82 °C**. An opening is only accepted if ECT **does not climb higher** for the rest of the log.
- **Big circuit** (regulation): a healthy engine holds **≈82–90 °C** regardless of speed.
- **Leaking thermostat:** at 70+ km/h the engine is clearly cooler than in town.
- **Not enough heat in severe frost:** ECT rises while driving and falls when parked with the heater on — this is not a thermostat fault.

Hand check: at an ECT of 70–75 °C the upper radiator hose should be cold.

## T32 specifics

The engine ECU does not report some standard parameters — this is normal:
O2 sensor B1S1 (the AF sensor, PID 24, is used instead), intake manifold pressure (the engine uses a MAF),
outside temperature and fuel level (known to the instrument cluster), ECU fuel rate (PID 5E),
oil temperature and fuel pressure. Outside temperature is estimated from intake air,
fuel use from the MAF (for accuracy, do a full-tank-to-full-tank test and set the correction factor).

## Building from source

No Gradle or AndroidX: `aapt2` → `javac` (`-source 8`) → `d8` → `tools/zipalign.py` → `apksigner`.
Tool paths are set at the top of `tools/build.sh`.
**The signing key is not in the repository** — a build signed with another key will not install over the existing app.

## Changelog

See [CHANGELOG.md](../CHANGELOG.md).
