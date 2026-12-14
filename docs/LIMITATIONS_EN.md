# Known limitations

[日本語](LIMITATIONS_JA.md)

- Windows Installer installation and app operation were verified on Quest 2, Quest 3, and Quest 3S. With the QHY5III585C, v71 hardware checks verified 16-bit stills, SER recording to an external SSD, and flat correction on all three headsets. Frame rates and extended capture on Quest 2 and Quest 3S have not been individually characterized. Other registered QHY models can be tried when the app’s checks pass, but remain unverified on hardware. [Compatibility](COMPATIBILITY_EN.md)
- Long continuous capture is not guaranteed. Earlier development tests included frame stalls and USB reconnection cases. The three-minute development test limit was a test protocol. It does not establish a continuous operation limit or recommendation for users.
- USB power varies by camera, hub and power supply. Monitor battery, heat, and image delivery. Stop for abnormal heat, unstable power, or a frozen image, then check the cable and power before reconnecting. Headset charging through third-party hubs varies.
- The Windows Installer is not Authenticode-signed. Keep Windows protections enabled and verify files using the published SHA-256. Prompts depend on the acquisition path and Windows policy. [Windows installation](INSTALL_EN.md)
- Same-version update is skipped. Replacement of a differently signed app may lose settings and files. Verify shared-storage copies before accepting replacement.
- Follow optical safety practices for solar observation. A suitable solar filter must be secured in front of the observing optics. Using camera images or a headset does not ensure optical safety. [NASA solar safety](https://science.nasa.gov/eclipses/safety/)

- ZWO ASI tests used Quest 3 only. Large ROIs on ASI533MC Pro can run much slower in RAW16. See [Compatibility](COMPATIBILITY_EN.md).
