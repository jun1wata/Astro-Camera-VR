# Astro Camera VR: supported cameras and Quest headsets

[日本語](COMPATIBILITY_JA.md) · [Back to README](../README.md)

## QHY

| Camera | LIVE | Stills | SER to SSD |
| --- | :---: | :---: | :---: |
| QHY5III585C | ○ | ○ | ○ |
| QHY5III585M | △ | △ | △ |
| QHY5III462M / 678M | △ | △ | △ |
| QHY5III462C / 678C | △ | △ | △ |
| QHY5III174C / 174M, 178C / 178M, 200M, 290C / 290M, 568C / 568M | △ | △ | △ |
| QHY5II and unlisted QHY models | × | × | × |

QHY5III585C: 8-/16-bit stills and SER were verified on Quest 3, and 16-bit stills and SER on Quest 2 and 3S in v71.

## ZWO ASI

| Camera | LIVE | Stills | SER to SSD |
| --- | :---: | :---: | :---: |
| ASI533MC Pro | ○ | ○ | ○ |
| ASI290MM Mini | ○ | ○ | ○ |
| ASI120MM Mini | ○ | △ | △ |
| ASI120MM-S, ASI120MC-S, ASI174MM Mini, ASI220MM Mini | △ | △ | △ |
| ASI178MM, ASI178MC, ASI224MC, ASI290MM, ASI290MC | △ | △ | △ |
| ASI462MM, ASI462MC, ASI585MC, ASI662MC, ASI678MM, ASI678MC | △ | △ | △ |
| ASI183MM Pro, ASI183MC Pro, ASI294MM Pro, ASI294MC Pro, ASI533MM Pro, ASI585MC Pro | △ | △ | △ |
| ASI2400MC Pro, ASI2600MM Pro, ASI2600MC Pro, ASI6200MM Pro, ASI6200MC Pro | △ | △ | △ |

**○ Hardware verified · △ May work (not hardware-tested) · × Not supported**

△ means the feature can be tried but is not guaranteed.

The △ rows list test candidates named in the ARM64 library of the [official ZWO Android SDK](https://www.zwoastro.com/software/product-sdk/) used here. Recognition and capture on Quest are unverified. Unlisted models are unclassified.

ZWO results marked ○ are for Quest 3. On ASI120MM Mini, only 16-bit LIVE was verified. ZWO capture on Quest 2 and 3S has not been tested.

## Known limitations

- QHY5III585C can drop frames when saving 2892×2180 8-bit SER.
- ASI533MC Pro can slow down at larger 16-bit ROIs. Try 2560×2560 or smaller if capture speed matters.
- Quest Pro is untested. SVBONY, Player One, ToupCam, standard USB webcams and Canon/Sony mirrorless cameras are outside the scope of this version.

[Report camera compatibility](https://github.com/jun1wata/Astro-Camera-VR/issues/new?template=camera_compatibility.yml) · [Known limitations](LIMITATIONS_EN.md) · [Model identification data for developers](../app-source/config/usb-camera-profiles.json)
