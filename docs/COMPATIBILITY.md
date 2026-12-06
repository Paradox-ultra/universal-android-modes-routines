# Compatibility matrix

The in-app **Settings › Device compatibility** screen computes support live on each device using
API/feature checks (not manufacturer names). This file records what has actually been tested.

## Tested

| Device | Android | Build | Result |
|---|---|---|---|
| Android Emulator `sdk_gphone64_x86_64` (Medium Phone AVD) | 17 (API 37) | v0.2.0-alpha debug and minified | Install, launch, navigation, mode create/activate/deactivate with exact restore, template import → routine, background charger trigger, reboot recovery (see TESTING.md) |

**No physical device has been tested yet.** Priority targets for the next round:
Xiaomi/Redmi/POCO (HyperOS), OnePlus (OxygenOS), Pixel, Motorola, vivo/iQOO, OPPO/Realme, Nothing.

## Expected support by capability (standard APIs, Android 10–17)

| Capability | Status | Notes |
|---|---|---|
| Brightness / adaptive brightness / timeout | Supported with permission (Modify system settings) | Max brightness read from the framework config (255 on Pixel; 2047/4095 on many Xiaomi/OPPO) |
| Media / ring / notification / alarm volume | Supported | Ring/notification changes are blocked while DND is on without DND access; on many devices notification volume is tied to ring volume |
| Ringer mode, DND | Supported with permission (DND access) | Android 15+ creates an app-owned "implicit" DND rule; alarms-only/total silence forces the ringer silent |
| Time triggers | Supported | Exact only with "Alarms & reminders"; otherwise inexact |
| Screen/charger/battery/headset/Wi-Fi triggers | Supported | Need the listener foreground service; aggressive OEMs may still kill it — see OEM table |
| Bluetooth / boot triggers | Supported | Manifest broadcasts; some OEMs block boot receivers without Autostart |
| Notification trigger | Supported with permission | Notification access |
| Wi-Fi / Bluetooth / mobile data / airplane / location / battery saver toggles | Restricted by Android | Settings panel shortcuts offered |
| Shizuku | Detection only | |
| Root | Not implemented | |

## OEM background restrictions (guidance shown in-app)

| OEM | Typical setting needed |
|---|---|
| Xiaomi / Redmi / POCO | Autostart on; Battery saver "No restrictions"; lock in recents |
| OnePlus / OPPO / Realme | Allow auto-launch and background activity; battery "Unrestricted" |
| vivo / iQOO | Autostart; "High background power consumption" |
| Pixel, Motorola, Nothing, Sony, ASUS, Lenovo | Battery "Unrestricted" usually sufficient |
