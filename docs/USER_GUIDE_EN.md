# Astro Camera VR operation manual

[日本語](USER_GUIDE_JA.md) · [Installation](INSTALL_EN.md) · [Compatibility](COMPATIBILITY_EN.md)

For installation or updates, use **[Windows Installer 1.0.8.0](https://github.com/jun1wata/Astro-Camera-VR/releases/latest/download/Astro-Camera-VR-Installer.exe)**. [Installation and update instructions](INSTALL_EN.md)

## 1. Connect the camera

After installing Astro Camera VR, unplug the PC’s USB cable from Quest. Connect the QHY camera to Quest with a USB cable. Quest prompts you for USB access or which app to open, then launches the app. If the app does not open, go to **Library → Unknown Sources**, open **Astro Camera VR**, grant USB access, and select **Connect** in the app. On the QHY5III585C, the first image appears after RAM firmware transfer and USB redetection. Keep USB connected and supply power through the hub if needed.

![Example system with Quest, a QHY camera, a USB hub, and a power supply](../images/system_image.jpg)

*Example setup. The QHY camera and Quest are connected through a powered USB hub.*

## 2. LIVE display and capture settings

Wait for the **LIVE** image. The live view uses RAW8. For cameras with a recognized Bayer pattern, select **Color** or **Mono**. You can view a monochrome image even with a color camera. Use **Select ROI** to choose a capture region for your camera, then wait for LIVE to resume after the change.

![English LIVE screen showing ROI, exposure, gain, USB Traffic, and save controls](../images/screen_shot_en.jpeg)

*Example LIVE screen. Use the panel to the right of the live image to adjust capture and image display settings.*

| Control | Use |
|---|---|
| **Exposure (µs)** / **Gain** | Enter the initial values before selecting **Connect**. Use the exposure and gain sliders during LIVE. Check the camera SDK’s displayed range and step size. When the SDK can read back a value, the app shows it separately from the requested value. |
| **Offset** | Enter the camera’s initial offset before selecting **Connect**. To change the initial value, disconnect and reconnect. There is no dedicated LIVE offset slider. |
| **USB Traffic** | Use the slider to change the value. The percentage range and step size come from the SDK. Wait for LIVE to pause, the setting to apply, and LIVE to resume. |
| **Brightness** / **Contrast** / **Display gamma** | Adjust the display. Brightness ranges from −128 to +128. Contrast ranges from 0.10 to 4.00 in steps of 0.05, and gamma ranges from 0.20 to 3.00 in steps of 0.01. The defaults are 0, 1.00, and 1.00, respectively. |
| **RAW RGB histogram** | Use it to assess the brightness and saturation of the sampled pixels. Clipping is estimated. |

**Use the trigger on the right controller to place the blue crosshair on the LIVE image. Move the thumbstick up to zoom in or down to zoom out around the crosshair.**

### Adjust and restore settings

Exposure is measured in microseconds (µs). When supported, adjust exposure and gain with the LIVE sliders. The ▲ and ▼ buttons next to each value change exposure by 100 µs and gain or offset by 1 per press, within the camera's supported range. **USB Traffic** changes the balance between capture rate and CPU load; adjusting it may briefly pause LIVE. Brightness, contrast, and gamma affect the display only.

The app remembers exposure, gain, offset, USB Traffic, ROI, and the Monochrome/Color selection. Camera settings are applied on connection. If the saved ROI is unavailable, the app selects a supported one.

## 3. Save and review images

Use **Still Image** to save a 16-bit RAW + PNG still when the camera supports RAW16. Wait for the capture to finish and LIVE to return. Select **Preview** after disconnecting to browse saved images on Quest.

### Record RAW16 SER to an external SSD

On Quest 2, 3, or 3S, connect the QHY camera and an exFAT SSD through a USB 3 hub with PD power. Select a writable location on the SSD with **Drive**. Recordings and still copies on the SSD are grouped by the Quest's local date.

1. Connect the camera and start LIVE. Press **SER録画** (Record SER) when the button is available.
2. Watch the LIVE image and the status line. The FPS display uses the capture timestamps from the last three seconds; the saved-frame count and drops are shown separately.
3. Press **録画停止** (Stop Recording). Wait for LIVE to resume and for the files to finish saving. A completed recording has a name such as **20_44_23.ser** and a matching **20_44_23.CameraSettings.txt** in the date folder. The SER includes per-frame timestamps. A .ser.part file is unfinished.
4. To unplug the SSD, press **Safe Eject** and then **OK**. Eject the SSD in Quest's storage settings before unplugging. If the headset does not offer an Eject option, turn it off completely first. To use an ejected drive again, unplug and reconnect its USB cable, then reselect the drive if needed.

Tested on Quest 3 with a QHY5III585C. A 15-minute 48.8-second RAW16 development test at 2892 × 2180 with flat correction enabled recorded 9,460 frames at 9.97 fps on average; the capture log reported zero drops and repeats. Results depend on camera settings, USB equipment, and the SSD.

### Flat correction

With uniform, steady illumination and the intended ROI, press **Capture Flat**. The app averages 20 valid frames without requiring a dark frame. If it cannot make a usable flat, it displays the reason, such as insufficient light, clipping, or changing illumination. The master is saved as a 16-bit PNG in the date folder's **flat** subfolder.

Check **Apply Flat** to correct both the LIVE display and subsequent SER recordings. The most recent flat can be reused for another recording or after reconnecting, provided the camera and capture geometry match. Changing exposure, gain, offset, or display adjustments does not invalidate it. Retake the flat if the optical setup changes.

## 4. Diagnostics and reporting

Open **Diag**, select an outcome, and fill in what you know about the model printed on the camera body, the USB hub, the power setup, and the steps to reproduce the issue. Review the English summary and details. Use **Copy** or **Save** for TXT or JSON. **Report to GitHub** opens the issue page in a browser after confirmation. Sign in if needed, review the contents, then paste and submit the report yourself. The app does not submit reports automatically. Check your notes and attachments for personal information before posting. [Report an issue](https://github.com/jun1wata/Astro-Camera-VR/issues/new)

Open **License → QHYCCD SDK** for the QHY rights information and the legacy Express Logic ThreadX copyright notice. Under **THIRD_PARTY_NOTICES**, choose the Japanese or English document.

## 5. Disconnect and observe safely

Select **Disconnect** before unplugging the cable. If LIVE stops, end capture and check the USB connection, power supply, battery level, and heat before reconnecting. Session durations used in development were test conditions. Continuous operation depends on your setup. [Known limitations](LIMITATIONS_EN.md)

![Quest in use next to a solar telescope](../images/solar_observation.jpg)

*Example of Astro Camera VR in use during solar observation. If you look through the eyepiece while adjusting a solar telescope, first verify that its solar filter is securely in place and blocks unsafe sunlight. Use an optical system designed for solar observation and a suitable solar filter.* [NASA solar safety](https://science.nasa.gov/eclipses/safety/)