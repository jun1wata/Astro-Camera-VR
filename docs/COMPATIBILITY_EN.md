# Camera and headset compatibility

[日本語](COMPATIBILITY_JA.md)

## Cameras

The shipped Android ARM64 SDK runtime is 26.6.8.12. A USB ID, a model string or an embedded firmware image is evidence for identification only. RAW16 requires a known model and pixel layout, plus the SDK capability check.

| Camera or family | Classification in 0.2.9.1 | RAW8 / RAW16 / display | USB RAM firmware |
|---|---|---|---|
| QHY5III585C | Hardware-confirmed on Quest 3 | RAW8 LIVE, color/mono view and capability-gated RAW16 still capture | Verified 1618:0585 → 1618:0586 |
| QHY5III585M | Experimental profile, hardware unverified. LIVE is blocked by the SDK-version condition in this build | No confirmed RAW8 or RAW16. Mono candidate | Shares the 585 family USB route. Transfer permission is at the family level. This proves no 585M real-device result |
| QHY5III462M / QHY5III678M | Experimental runtime-only profiles, hardware unverified. LIVE is blocked by the SDK-version condition in this build | RAW8 trial path in source, no confirmed capture or enabled RAW16 layout. Mono candidates | Runtime 1618:0463 / 1618:0679. The app does not send their Boot firmware |
| QHY5III174 / 178 / 200 / 290 / 568 families | USB/SDK identification candidates with unverified runtime trial profiles | No confirmed RAW8, color/mono operation or RAW16. LIVE is blocked by the SDK-version condition | Runtime IDs 0175 / 0179 / 0201 / 0291 / 0569 (VID 1618). No Boot transfer |
| QHY5II and other unlisted QHY | QHY5II has an observation-only entry. Other models may have SDK identifiers, with no supported acquisition path in this release | Unverified or unavailable | No supported Boot transfer |
| ZWO ASI, ToupCam, Player One, generic UVC | Unsupported by this release | Unavailable | Unavailable |

The non-baseline trial path compares the measured SDK version to 24.11.20.16, which remains in the camera profile table. With the bundled 26.6.8.12 SDK it rejects trial capture. The known 585C uses the baseline path and its own capability checks. For cases outside the confirmed combination, use a diagnostic report instead of assuming a match from USB identification. [Profile table](../app-source/config/usb-camera-profiles.json) [Trial gate](../app-source/app/src/main/java/com/jun1wata/astrocameravr/CameraCapabilities.java)

## Headsets

| Headset | Installed using the Windows Installer | App operation on hardware | Scope |
|---|---|---|---|
| Meta Quest 2 | Verified | Verified | Capture with QHY5III585C also verified on hardware |
| Meta Quest 3 | Verified | Verified | Capture with QHY5III585C also verified on hardware |
| Meta Quest 3S | Verified | Verified | Capture with QHY5III585C also verified on hardware |
| Meta Quest Pro and other headsets | Unverified | Unverified | — |

For Quest 2 and Quest 3S, feature-specific results such as FPS, CPU load, memory usage, extended capture, and RAW16 saving remain unverified. See the camera table above for the hardware-verified camera pairing.

[Known limitations](LIMITATIONS_EN.md) [Report camera compatibility](https://github.com/jun1wata/Astro-Camera-VR/issues/new?template=camera_compatibility.yml)
