# Astro Camera VR

<a href="https://github.com/jun1wata/Astro-Camera-VR/releases/latest/download/Astro-Camera-VR-Installer.exe"><img src="https://img.shields.io/badge/Download%20Windows%20Installer-0078D4?style=for-the-badge" alt="Download the Windows Installer (.exe)" height="36"></a>

**[Download the Windows Installer (.exe)](https://github.com/jun1wata/Astro-Camera-VR/releases/latest/download/Astro-Camera-VR-Installer.exe)** · Windows 11 x64 · Free · About 87 KB

1. Download the Installer EXE to your PC. This is the only file you need to download.
2. Connect your Quest to your PC using a USB data cable.
3. When you launch the Installer, a Windows security warning may appear. Click More info, then click Run anyway.
4. When the Installer window appears, select Install.
5. Once the installation is complete, follow the instructions displayed on your PC. Put on your Quest headset and grant the required permissions for USB connectivity and app execution. The Astro Camera VR screen will then appear in your Quest's virtual space.

On first use, follow the [installation guide](docs/INSTALL_EN.md) to enable Quest Developer Mode and prepare for USB debugging.

[日本語](README_JA.md) · [Operation manual](docs/USER_GUIDE_EN.md) · [Installation guide](docs/INSTALL_EN.md)

## 1. Overview

Astro Camera VR displays images from a USB QHYCCD astronomy camera on a large virtual screen in a Meta Quest headset. The camera connects directly to Quest over USB, so observing requires neither a PC nor a controller box such as ASIAir or SynLink. Use a PC to install and update the app. The app was developed for detailed viewing of targets such as the Sun in H-alpha, particularly in bright outdoor conditions.

![View inside Quest showing the Astro Camera VR LIVE screen next to a telescope](images/quest_vrimage.jpeg)

*An example of an actual H-alpha solar image in Quest. The large Astro Camera VR screen appears over the surroundings shown by passthrough.*

## 2. Features

- LIVE display, capture settings, and image display controls on Quest
- RAW + PNG still capture, including 16-bit saving when the camera meets the requirements
- Saved-image browsing, diagnostic exports, and camera compatibility reports
- Easy installation on Quest with the Windows Installer

## 3. Supported devices and requirements

**Meta Quest 2, 3, 3s with QHY5III585C** is the only camera and headset combination verified in hardware. See the table for camera connection support based on the QHY SDK. The Windows Installer was tested on **Windows 11 x64**. Windows Installer installation and application operation were verified on **Meta Quest 2, Meta Quest 3, and Meta Quest 3S**. [Compatibility table](docs/COMPATIBILITY_EN.md)

## 4. Equipment

Prepare a verified Quest and QHY camera and a USB data cable. Use a powered USB hub and an external power supply for stable operation. Initial setup requires a Windows 11 x64 PC and an internet connection.

![Quest, astronomy camera, USB hub, power adapter and cables](images/system_image.jpg)

*Example system layout. Use a USB hub and power supply appropriate for your equipment.*

## 5. Prepare your Quest

In the Meta Horizon mobile app, open the settings for your configured Quest and turn on Developer Mode. Connect the headset to the PC with a USB data cable and approve USB debugging on Quest.

## 6. Install with the Windows Installer

Connect Quest to the PC over USB. Download **[Astro-Camera-VR-Installer.exe](https://github.com/jun1wata/Astro-Camera-VR/releases/latest/download/Astro-Camera-VR-Installer.exe)**. Run the Installer and select **Install**. It downloads the APK from GitHub and obtains Google's official Platform-Tools when needed. It verifies the APK hash and signing certificate before installation. Wait for 100% and the completion screen, then select **Finish**. To get the APK without connecting Quest, select **Download APK Only**. [Installation guide](docs/INSTALL_EN.md)

## 7. Connect the QHY camera

After installation, disconnect the USB cable between the PC and Quest. Connect the QHY camera to Quest. When asked, grant USB access and select which app should open when the camera is connected. To launch the app yourself, open **Library → Unknown Sources** and select **Astro Camera VR**. Supply power through a USB hub as needed. [Meta’s official guide](https://developers.meta.com/vr/documentation/android-apps/enable-developer-mode/)

## 8. Basic operation

Press Connect on the app screen and wait for the live image to appear. You can switch between ROI, Monochrome, and Color modes. Camera and display settings can be adjusted in real time using the control panel on the right. When you finish observing, press Disconnect before unplugging the camera. [Operation manual](docs/USER_GUIDE_EN.md)

**Use the trigger on the right controller to place the blue crosshair on the LIVE image. Move the thumbstick up to zoom in or down to zoom out around the crosshair.**

![English LIVE panel and solar image](images/screen_shot_en.jpeg)

*Example LIVE screen. You can adjust capture and image display settings.*

## 9. Capture settings

Exposure is measured in microseconds (µs). Use the available LIVE sliders for exposure and gain, and use the **Offset** field when supported. Adjust **USB Traffic** to tune the frame rate and CPU usage. Changing it may briefly pause LIVE before it resumes. Use **Brightness**, **Contrast**, and **Display gamma** to adjust the display. [Settings and ranges](docs/USER_GUIDE_EN.md)

## 10. Save and review images

Under **Save RAW + PNG**, select **8-bit** or, when enabled, **16-bit**. After a 16-bit save, wait for capture to finish and RAW8 LIVE to resume. After disconnecting, select **Preview** to browse saved images. [Saving and preview](docs/USER_GUIDE_EN.md)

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
