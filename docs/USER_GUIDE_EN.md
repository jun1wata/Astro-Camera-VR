# Astro Camera VR operation manual

[日本語](USER_GUIDE_JA.md) · [Installation](INSTALL_EN.md) · [Compatibility](COMPATIBILITY_EN.md)

For installation or updates, use **[Windows Installer 1.0.9.0](https://github.com/jun1wata/Astro-Camera-VR/releases/download/v0.2.11.0/Astro-Camera-VR-Installer.exe)**. [Installation and update instructions](INSTALL_EN.md)

## 1. Connect the camera

After installing Astro Camera VR, unplug the PC’s USB cable from Quest. Connect the camera to Quest with a USB cable. Quest prompts you for USB access or which app to open, then launches the app. If the app does not open, go to **Library → Unknown Sources**, open **Astro Camera VR**, grant USB access, and select **Connect** in the app. On the QHY5III585C, the first image appears after RAM firmware transfer and USB redetection. Keep USB connected and supply power through the hub if needed.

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

Exposure is measured in microseconds (µs). When supported, adjust exposure and gain with the LIVE sliders. The ▲ and ▼ buttons next to each value change exposure by 100 µs and gain or offset by 1 per press, within the camera's supported range. Adjust **USB Traffic** on QHY; LIVE may pause briefly. On ZWO, **Capture Slowdown** at 0 adds no pacing. Increase it to slow capture. USB bandwidth is managed automatically. Brightness, contrast, and gamma affect the display only.

The app remembers exposure, gain, offset, USB Traffic, ROI, and the Monochrome/Color selection. Camera settings are applied on connection. If the saved ROI is unavailable, the app selects a supported one.

## 3. Save and review images

Under **Image bit depth**, select **8** or **16** if supported. The app remembers the selection and uses it for LIVE capture, stills and SER. **Still Image** saves RAW, PNG and a capture-settings TXT. Wait for the capture to finish and LIVE to return. Select **Preview** after disconnecting to browse saved images on Quest.

<a name="ser-recording"></a>

### Record SER to an external SSD

1. On Quest 2, 3, or 3S, connect the supported camera and an exFAT SSD through a USB 3 hub with PD power. Select a writable SSD location with **Drive**.
2. Connect the camera, wait for LIVE, and set your ROI (capture area), exposure, and gain. For an uncorrected recording, clear **Apply Flat**. To record with correction, [capture a flat](#flat-correction) first and check **Apply Flat**.
3. Press **SER録画** (Record SER). For a new setup, make a short trial recording and watch the live image and status line.
4. Press **録画停止** (Stop Recording). Wait for saving to finish and normal LIVE to resume. If you need to unplug the SSD, [eject it safely](#safe-eject).

**Read the recording status:** The number after `SER16` counts frames saved to the SSD. `drop` counts frames that could not enter the app’s write queue. The `fps` value uses the latest three seconds of capture timestamps, not instantaneous SSD throughput or LIVE display FPS. Changing exposure during recording can temporarily lengthen frame intervals. Keep settings fixed when comparing capture rates.

**Check your files:** The folder for the Quest’s local date (`YYYY-MM-DD`) contains a pair such as `22_42_31.ser` and `22_42_31.CameraSettings.txt`. The SER holds per-frame timestamps; the TXT describes settings such as exposure, gain, ROI, and whether flat correction was applied. A `.ser.part` file has not been finalized. After recording, open the `.ser` on a PC and check that you can read the first and last frames.

**Estimate SSD space:** A 2892 × 2180 RAW16 recording at 10 fps uses roughly 7.6 GB per minute for image data. Actual use varies with ROI and capture rate.

**Flat correction on ZWO:** The hardware recording tests used flat correction off. Use a master that matches the camera, ROI and bit depth.

<a name="flat-correction"></a>

### Capture and apply flat correction

A flat helps correct uneven illumination such as vignetting or dust shadows. Astro Camera VR averages **20 valid frames** to make a master flat. It does not require dark frames.

1. Select an SSD location with **Drive**. Keep the same camera, ROI, filter, and optical setup you will use for recording. Apply steady, even illumination with a flat panel or similar source. Adjust capture exposure so the flat is neither too dark nor clipped.
2. Press **Capture Flat**. Keep the light and optics steady while the app collects the 20 frames. The master is saved as a 16-bit PNG in the date folder’s `flat` subfolder.
3. Check **Apply Flat** and check the result in LIVE. Return to the target, adjust exposure as needed, then press **SER録画** (Record SER). Clear the checkbox before you start recording if you want to save the uncorrected frames.
4. After recording, look for `FlatCorrection=On` in the camera settings TXT. To keep the master flat with the recording, save the file listed under `FlatFile` alongside the SER.

**If flat capture fails:** Increase capture exposure or panel brightness if the flat is too dark; reduce them if it clips. If the illumination changes between frames, use a steadier source. If **Apply Flat** is disabled, check that the current camera, ROI, and readout match the flat. Changing exposure, gain, offset, or display adjustments does not invalidate the flat. Retake it after optical changes such as changing the filter or rotating the camera.

**If only the PNG export fails:** When the app says correction is available, you can still use the current flat. The recording TXT shows `FlatFile=Not saved`. If you need the PNG, check the SSD connection and free space, then recapture the flat.

<a name="safe-eject"></a>

### Safely eject the SSD

Stop recording and wait for files to finish saving. Select **Safe Eject**, then **OK**. Eject the SSD in Quest’s storage settings before unplugging it. If Quest offers no eject option, power it off completely before unplugging. To use the drive again, reconnect the USB cable and select the destination again if needed.

## 4. Diagnostics and reporting

Open **Diag**, select an outcome, and fill in what you know about the model printed on the camera body, the USB hub, the power setup, and the steps to reproduce the issue. Review the English summary and details. Use **Copy** or **Save** for TXT or JSON. **Report to GitHub** opens the issue page in a browser after confirmation. Sign in if needed, review the contents, then paste and submit the report yourself. The app does not submit reports automatically. Check your notes and attachments for personal information before posting. [Report an issue](https://github.com/jun1wata/Astro-Camera-VR/issues/new)

Open **License → QHYCCD SDK** for the QHY rights information and the legacy Express Logic ThreadX copyright notice. Under **THIRD_PARTY_NOTICES**, choose the Japanese or English document.

## 5. Disconnect and observe safely

Select **Disconnect** before unplugging the cable. If LIVE stops, end capture and check the USB connection, power supply, battery level, and heat before reconnecting. Session durations used in development were test conditions. Continuous operation depends on your setup. [Known limitations](LIMITATIONS_EN.md)

![Quest in use next to a solar telescope](../images/solar_observation.jpg)

*Example of Astro Camera VR in use during solar observation. If you look through the eyepiece while adjusting a solar telescope, first verify that its solar filter is securely in place and blocks unsafe sunlight. Use an optical system designed for solar observation and a suitable solar filter.* [NASA solar safety](https://science.nasa.gov/eclipses/safety/)