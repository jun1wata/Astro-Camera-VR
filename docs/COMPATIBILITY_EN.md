# Astro Camera VR: supported cameras and Quest headsets

[日本語](COMPATIBILITY_JA.md) · [Back to README](../README.md)

**For a camera you can use now, choose the QHY5III585C (color). 16-bit stills, SER recording to an external SSD, and flat correction were verified with this camera on Meta Quest 2, 3, and 3S in v71.** The similarly named **QHY5III585M (monochrome camera) has not been verified for capture**.

## Tested camera and headset combinations

**Public v71 check (December 13, 2026):** The [GitHub release](https://github.com/jun1wata/Astro-Camera-VR/releases/tag/v0.2.10.31) was downloaded on a second Windows PC, and basic operation was verified with a QHY5III585C on Quest 3 / 3S. Additional hardware checks on Quest 2 and Quest 3S also confirmed 16-bit stills, SER recording, and flat correction.

| Camera and headset | LIVE view | 16-bit stills | SER recording to an external SSD and flat correction |
| --- | --- | --- | --- |
| **QHY5III585C + Quest 3** | **Verified on public v71**. Color and monochrome display modes | **Verified** | **Verified on v71** |
| **QHY5III585C + Quest 2** | **Verified** | **Verified on v71** | **Verified on v71** |
| **QHY5III585C + Quest 3S** | **Verified on public v71** | **Verified on v71** | **Verified on v71** |
| **Quest Pro and other headsets** | Not tested | Not tested | Not tested |

LIVE means viewing the camera feed in real time inside Quest. The monochrome display option changes how the color camera's image is shown; it does not imply support for a monochrome camera. Installation with the Windows Installer was also verified on Quest 2, 3, and 3S.

SER recording and flat correction are available in **v0.2.10.31 (v71)**. For SER recording to an external SSD, connect the QHY camera and external SSD through a USB 3 hub with PD power. [User guide](USER_GUIDE_EN.md)

## What you can try with your QHY camera

**If you own a model listed below, you can try 8-bit LIVE in v71.** Check whether you can see the camera feed in Quest first. If the app confirms RAW16 output and its image layout, you can also try **16-bit stills, SER recording to SSD, and flat correction**. These additional models have not yet been tested on hardware; the table explains what is possible to try and why. If prompted during connection, the app loads startup data into temporary camera memory only with your approval. It does not rewrite the camera firmware.

| Camera | What may work and why |
| --- | --- |
| **QHY5III585M** | **Strong candidate for monochrome LIVE.** It shares the app’s USB connection path with the verified 585C. If LIVE works, try a 16-bit still or monochrome SER next. |
| **QHY5III462M / 678M** | **Monochrome LIVE is worth trying.** v71 has model-specific startup and connection handling. Try stills, SER, and flats if the RAW16 check passes. |
| **QHY5III462C / 678C** | **Try 8-bit LIVE first.** If the camera reports its Bayer pattern, try color preview, and color SER if RAW16 is available. |
| **QHY5III174C / 174M, 178C / 178M, 200M, 290C / 290M, 568C / 568M** | **Try 8-bit LIVE on the listed variants.** v71 has startup and connection handling for them. If your model provides RAW16, start with a 16-bit still. |
| **QHY5II and other unlisted QHY models** | **Outside the trial.** The app may identify some models without being able to capture from them. |

## Not supported in this version

ZWO ASI (including ASI533MC Pro), SVBONY, Player One, ToupCam, generic USB webcams, and Canon/Sony mirrorless cameras cannot capture with this version. **If you are buying a camera specifically for Astro Camera VR, choose a hardware-verified pairing.**

If you try connecting an untested camera you already own, open **Diag** and report the full camera model, your Quest model, and the last stage that worked: recognition, connection, or LIVE.

[Report camera compatibility](https://github.com/jun1wata/Astro-Camera-VR/issues/new?template=camera_compatibility.yml) · [Known limitations](LIMITATIONS_EN.md) · [Model identification data for developers](../app-source/config/usb-camera-profiles.json)
