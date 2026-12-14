# Astro Camera VR

<a href="https://github.com/jun1wata/Astro-Camera-VR/releases/download/v0.2.11.0/Astro-Camera-VR-Installer.exe"><img src="https://img.shields.io/badge/Download%20Windows%20Installer-0078D4?style=for-the-badge" alt="Download Windows Installer 1.0.9.0 (.exe)" height="36"></a>

**[Download Windows Installer 1.0.9.0 (.exe)](https://github.com/jun1wata/Astro-Camera-VR/releases/download/v0.2.11.0/Astro-Camera-VR-Installer.exe)** · Windows 11 x64 · Free · About 87 KB

**Use Windows Installer 1.0.9.0 to update to v0.2.11.0.** [Release](https://github.com/jun1wata/Astro-Camera-VR/releases/tag/v0.2.11.0)

1. Download the Installer EXE to your PC. This is the only file you need to download.
2. Connect your Quest to your PC using a USB data cable.
3. When you launch the Installer, a Windows security warning may appear. Click More info, then click Run anyway.
4. When the Installer window appears, select Install.
5. Once installation is complete, follow the instructions on your PC. In the Quest headset, allow the USB connection and give the app permission to run when prompted. The Astro Camera VR screen will then appear in your Quest's virtual space.

On first use, follow the [installation guide](docs/INSTALL_EN.md) to enable Quest Developer Mode and prepare for USB debugging.

[日本語](README_JA.md) · [Operation manual](docs/USER_GUIDE_EN.md) · [Installation guide](docs/INSTALL_EN.md)

## 1. Overview

Astro Camera VR shows images from a supported QHYCCD or ZWO ASI astronomy camera connected by USB in the Meta Quest virtual space. The camera connects directly to Quest over USB, so observing requires neither a PC nor a controller box such as ASIAir or SynLink. Use a PC to install and update the app. The app was developed for detailed viewing of targets such as the Sun in H-alpha, particularly in bright outdoor conditions.

![View inside Quest showing the Astro Camera VR LIVE screen next to a telescope](images/quest_vrimage.jpeg)

*An example of an actual H-alpha solar image in Quest. The large Astro Camera VR screen appears over the surroundings shown by passthrough.*

## 2. Features

- View live images and adjust capture and display settings directly in Quest
- Choose 8- or 16-bit LIVE capture, stills and SER recording to SSD, with optional flat correction.
- Saved-image browsing, diagnostic exports, and camera compatibility reports
- Easy installation on Quest with the Windows Installer


**Capture guides:** [Record SER to SSD](docs/USER_GUIDE_EN.md#ser-recording) · [Capture and apply a flat](docs/USER_GUIDE_EN.md#flat-correction) · [Safely eject the SSD](docs/USER_GUIDE_EN.md#safe-eject)

## 3. Supported devices and requirements

**QHY5III585C** was verified on Quest 2, 3 and 3S in the previous release. **ZWO ASI533MC Pro and ASI290MM Mini** were tested on Quest 3 for LIVE, 8-/16-bit stills and SER to SSD. **ASI120MM Mini** was verified for LIVE only. The installer is for Windows 11 x64. [Compatibility](docs/COMPATIBILITY_EN.md)

## 4. Equipment

Prepare a verified Quest and supported camera and a USB data cable. Use a powered USB hub and an external power supply for stable operation. Initial setup requires a Windows 11 x64 PC and an internet connection.

![Quest, astronomy camera, USB hub, power adapter and cables](images/system_image.jpg)

*Example system layout. Use a USB hub and power supply appropriate for your equipment.*

## 5. Prepare your Quest

In the Meta Horizon mobile app, open the settings for your configured Quest and turn on Developer Mode. Connect the headset to the PC with a USB data cable and approve USB debugging on Quest.

## 6. Install with the Windows Installer

Connect Quest to the PC over USB. Download **[Astro-Camera-VR-Installer.exe](https://github.com/jun1wata/Astro-Camera-VR/releases/download/v0.2.11.0/Astro-Camera-VR-Installer.exe)**. Run the Installer and select **Install**. It downloads the APK from GitHub and obtains Google's official Platform-Tools when needed. It verifies the APK hash and signing certificate before installation. Wait for 100% and the completion screen, then select **Finish**. To get the APK without connecting Quest, select **Download APK Only**. [Installation guide](docs/INSTALL_EN.md)

## 7. Connect the camera

After installation, disconnect the USB cable between the PC and Quest. Connect the camera to Quest. When asked, grant USB access and select which app should open when the camera is connected. To launch the app yourself, open **Library → Unknown Sources** and select **Astro Camera VR**. Supply power through a USB hub as needed. [Meta’s official guide](https://developers.meta.com/vr/documentation/android-apps/enable-developer-mode/)

## 8. Basic operation

Press Connect on the app screen and wait for the live image to appear. You can switch between ROI, Monochrome, and Color modes. Camera and display settings can be adjusted in real time using the control panel on the right. When you finish observing, press Disconnect before unplugging the camera. [Operation manual](docs/USER_GUIDE_EN.md)

**Use the trigger on the right controller to place the blue crosshair on the LIVE image. Move the thumbstick up to zoom in or down to zoom out around the crosshair.**

![English LIVE panel and solar image](images/screen_shot_en.jpeg)

*LIVE view of the Sun in Hα. The right-hand panel shows the SER recording and flat-correction controls.*

## 9. Capture settings

Exposure is measured in microseconds (µs). When supported, adjust exposure and gain with the LIVE sliders. The ▲ and ▼ buttons next to each value change exposure by 100 µs and gain or offset by 1 per press, within the camera's supported range. Adjust **USB Traffic** on QHY; LIVE may pause briefly. On ZWO, **Capture Slowdown** at 0 adds no pacing. Increase it to slow capture. USB bandwidth is managed automatically. Brightness, contrast, and gamma affect the display only.

The app remembers exposure, gain, offset, USB Traffic, ROI, and the Monochrome/Color selection. Camera settings are applied on connection. If the saved ROI is unavailable, the app selects a supported one. [Operation manual](docs/USER_GUIDE_EN.md)

## 10. Save and review images

Under **Image bit depth**, select **8** or **16** if supported. The app remembers the selection and uses it for LIVE capture, stills and SER. **Still Image** saves RAW, PNG and a capture-settings TXT. Wait for the capture to finish and LIVE to return. Select **Preview** after disconnecting to browse saved images on Quest.

### Record SER to an external SSD

On Quest 2, 3, or 3S, connect the supported camera and an exFAT SSD through a USB 3 hub with PD power. Select a writable location on the SSD with **Drive**. Recordings and still copies on the SSD are grouped by the Quest's local date.

1. Connect the camera and start LIVE. Press **SER録画** (Record SER) when the button is available.
2. Watch the LIVE image and the status line. The FPS display uses the capture timestamps from the last three seconds; the saved-frame count and drops are shown separately.
3. Press **録画停止** (Stop Recording). Wait for LIVE to resume and for the files to finish saving. In the date folder, recordings use the hour_minute_second format, such as **20_44_23.ser**, with a matching **20_44_23.CameraSettings.txt**. The SER includes per-frame timestamps. A .ser.part file is unfinished.
4. To unplug the SSD, press **Safe Eject** and then **OK**. Eject the SSD in Quest's storage settings before unplugging. If the headset does not offer an Eject option, turn it off completely first. To use an ejected drive again, unplug and reconnect its USB cable, then reselect the drive if needed.

Tested on Quest 3 with a QHY5III585C. In a roughly 15-minute RAW16 recording test at 2892 × 2180 with flat correction enabled, the app recorded 9,460 frames at an average of 9.97 fps; the capture log reported zero drops and repeats. Results depend on camera settings, USB equipment, and the SSD.

### Flat correction

Use the same ROI as your recording. With even, steady illumination, press **Capture Flat**. The app averages 20 valid frames to make the master flat. Dark-frame capture is not supported. If it cannot make a usable flat, it displays the reason, such as insufficient light, clipping, or changing illumination. The master is saved as a 16-bit PNG in the date folder's **flat** subfolder.

Check **Apply Flat** to correct both the LIVE display and subsequent SER recordings. The most recent flat can be reused for another recording or after reconnecting, provided the camera and capture geometry match. Changing exposure, gain, offset, or display adjustments does not invalidate it. Retake the flat if the optical setup changes.

To verify that correction was applied to the recording, look for `FlatCorrection=On` in the matching camera settings TXT. If you want uncorrected frames, clear **Apply Flat** before starting the recording.

## 11. Diagnostics and compatibility reports

Open **Diag** to review the English report. Copy it or save it as TXT or JSON. **Report to GitHub** opens the browser. Sign in if needed and submit the issue manually. Before sharing, check your notes, logs, and attachments for personal information. [Report an issue](https://github.com/jun1wata/Astro-Camera-VR/issues/new)

## 12. Update

Connect Quest to the PC and select **Update**. Android installs a newer release with the same signing certificate over the existing app. If the same version is already installed, the Installer reports that it is current and skips the update. When switching from a differently signed version, the Installer asks you to confirm. Accepting the replacement may remove settings and saved images. [Updates and replacement](docs/INSTALL_EN.md)

## 13. Troubleshooting

If the app is missing on Quest, check Developer Mode, the USB data connection, and USB debugging permission. If APK verification fails, download it again from Releases and compare the published SHA-256. If LIVE stops, disconnect, check USB and power, and reconnect when the equipment is ready. [Troubleshooting](docs/INSTALL_EN.md)

## 14. Safety and known limitations

Monitor the Quest battery, heat, and USB power. Stop capture if you notice unusual heat, rapid battery drain, unstable power, or a frozen image. Testing of prolonged continuous operation has been limited. Observe the Sun only with a safe optical setup designed for solar observation and an appropriate solar filter secured in front of the optics. Viewing the image through Quest does not remove the need to verify the safety of the optics. [Known limitations](docs/LIMITATIONS_EN.md) [NASA solar safety](https://science.nasa.gov/eclipses/safety/)

## 15. Source and builds

On GitHub, **Code → Download ZIP** downloads the source code. Use the Installer EXE to install the app.

The Android source is in app-source/. The Windows Installer is in gui/, installer/, scripts/, and verification/. Normal installation uses the finished APK and requires no development environment. [Developer build instructions](docs/BUILD_EN.md)

## 16. License

Project-authored code is released under the MIT License. [LICENSE](LICENSE)

## 17. Third-party software

The free finished APK includes the official QHYCCD SDK and its embedded firmware with QHYCCD’s permission. Those components have their own terms. Open **License → QHYCCD SDK** to see the legacy Express Logic ThreadX notice. Releases provides libusb’s corresponding source and replacement instructions. [Third-party notices](THIRD_PARTY_NOTICES.md) [libusb replacement and re-signing](docs/LIBUSB_REPLACEMENT_JA_EN.md)

## 18. Acknowledgements and copyright

Thank you to everyone who helped test Quest, the camera, and the Windows Installer. Copyright (c) 2026 Junichi Watanabe.
