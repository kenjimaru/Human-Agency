# Device matrix

T0 audit on 2026-12-12. Physical device inventory was verified through ADB. USB and wireless ADB on the OPPO matched the same hardware serial, which is omitted here.

| Device | Observed software | T0 coverage |
| --- | --- | --- |
| Samsung Galaxy A33 5G | Unobserved | Primary target. No ADB transport. |
| OPPO Reno2 F | LineageOS 23.2 GSI, Android 16 / API 36 | Primary target. ADB reachable over USB and wireless. Android lock screen prevented dashboard verification. |
| Sony Xperia XZ3 SOV39 | Expected LineageOS 22.2 | No ADB transport. |
| Nokia 6.1 Plus | Expected LineageOS 21 | No ADB transport. |
| Acer Iconia P10-11 | Evolution X GSI build, Android 15 / API 35. Vendor properties identify P10-11 / Frontier. | ADB reachable. Android lock screen prevented dashboard verification. Final ROM pending. |
| Android emulator | Android 16 / API 36, AOSP x86_64, 2560 × 1600 | Passed debug APK install and offline cold launch. UI hierarchy contained the dashboard readiness text. |

API 31 is the configured installation floor. Minimum-API runtime behavior and physical phone and tablet layouts remain unverified. The RDFIT WATCH4 PRO and Bluetooth earbuds are future integrations.
