# Astro Camera VR: supported cameras and Quest headsets

[日本語](COMPATIBILITY_JA.md) · [Back to README](../README.md)

**For a camera you can use now, choose the QHY5III585C (color). For SER recording and flat correction, the tested pairing is that camera with Meta Quest 3.** The similarly named **QHY5III585M (monochrome camera) has not been verified for capture**.

## Tested camera and headset combinations

| Camera and headset | LIVE view | 16-bit stills | SER recording to an external SSD and flat correction |
| --- | --- | --- | --- |
| **QHY5III585C + Quest 3** | **Verified**. Color and monochrome display modes | **Verified** | **Verified on v71** |
| **QHY5III585C + Quest 2** | **Verified** | Not tested | Not tested |
| **QHY5III585C + Quest 3S** | **Verified** | Not tested | Not tested |
| **Quest Pro and other headsets** | Not tested | Not tested | Not tested |

LIVE means viewing the camera feed in real time inside Quest. The monochrome display option changes how the color camera's image is shown; it does not imply support for a monochrome camera. Installation with the Windows Installer was also verified on Quest 2, 3, and 3S.

SER recording and flat correction are available in **v0.2.10.31 (v71)**. For SER recording on Quest 3, connect the QHY camera and external SSD through a USB 3 hub with PD power. [User guide](USER_GUIDE_EN.md)

## Untested QHY cameras: what looks promising?

**v71 lets you try experimental capture on the registered models below.** The app checks the camera and vendor runtime before trying 8-bit LIVE. When RAW16 and either monochrome or the Bayer pattern are confirmed, you can also try 16-bit stills, SER and flat correction. The additional models have not been verified on hardware. If prompted during connection, the app loads startup data into temporary camera memory only after your approval; it does not rewrite the camera firmware.

| Camera | What looks promising and what to test |
| --- | --- |
| **QHY5III585M** | **First model to try.** It shares the USB path of the verified 585C. Start with monochrome LIVE; tests on the 585C do not count for the 585M. |
| **QHY5III462M / 678M** | **Monochrome trial.** Verify recognition and LIVE before trying the 16-bit features. |
| **QHY5III462C / 678C** | **Color trial.** Color display and RAW16 require a Bayer pattern reported by the camera. |
| **QHY5III174C / 174M, 178C / 178M, 200M, 290C / 290M, 568C / 568M** | **Individual model trials.** Check connection, 8-bit LIVE, a 16-bit still, and a short SER recording in that order. |
| **QHY5II and other unlisted QHY models** | **Outside the trial.** The app may identify some models without being able to capture from them. |

## Not supported in this version

ZWO ASI (including ASI533MC Pro), SVBONY, Player One, ToupCam, generic USB webcams, and Canon/Sony mirrorless cameras cannot capture with this version. **If you are buying a camera specifically for Astro Camera VR, choose a hardware-verified pairing.**

If you try connecting an untested camera you already own, open **Diag** and report the full camera model, your Quest model, and the last stage that worked: recognition, connection, or LIVE.

[Report camera compatibility](https://github.com/jun1wata/Astro-Camera-VR/issues/new?template=camera_compatibility.yml) · [Known limitations](LIMITATIONS_EN.md) · [Model identification data for developers](../app-source/config/usb-camera-profiles.json)
