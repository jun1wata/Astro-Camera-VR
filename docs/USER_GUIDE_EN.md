# Astro Camera VR operation manual

[日本語](USER_GUIDE_JA.md) · [Installation](INSTALL_EN.md) · [Compatibility](COMPATIBILITY_EN.md)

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

## 3. Save and review images

Under **Save RAW + PNG**, **8-bit** saves the next valid RAW8 frame. Use **16-bit** to capture a still. LIVE pauses, then the app attempts to restore RAW8 after capture. Wait for the save result before disconnecting. Images are kept in the app’s storage. Select **Disconnect**, then **Preview** to browse them. Before replacing the app, use **Move** in the saved-image view to move files you want to keep to shared storage. Verify that the files are in the destination.

## 4. Diagnostics and reporting

Open **Diag**, select an outcome, and fill in what you know about the model printed on the camera body, the USB hub, the power setup, and the steps to reproduce the issue. Review the English summary and details. Use **Copy** or **Save** for TXT or JSON. **Report to GitHub** opens the issue page in a browser after confirmation. Sign in if needed, review the contents, then paste and submit the report yourself. The app does not submit reports automatically. Check your notes and attachments for personal information before posting. [Report an issue](https://github.com/jun1wata/Astro-Camera-VR/issues/new)

Open **License → QHYCCD SDK** for the QHY rights information and the legacy Express Logic ThreadX copyright notice. Under **THIRD_PARTY_NOTICES**, choose the Japanese or English document.

## 5. Disconnect and observe safely

Select **Disconnect** before unplugging the cable. If LIVE stops, end capture and check the USB connection, power supply, battery level, and heat before reconnecting. Session durations used in development were test conditions. Continuous operation depends on your setup. [Known limitations](LIMITATIONS_EN.md)

![Quest in use next to a solar telescope](../images/solar_observation.jpg)

*Example of Astro Camera VR in use during solar observation. If you look through the eyepiece while adjusting a solar telescope, first verify that its solar filter is securely in place and blocks unsafe sunlight. Use an optical system designed for solar observation and a suitable solar filter.* [NASA solar safety](https://science.nasa.gov/eclipses/safety/)