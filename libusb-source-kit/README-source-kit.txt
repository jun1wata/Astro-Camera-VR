Astro Camera VR Stage 2.8.9 - libusb corresponding source (local preparation)

Component: libusb v1.0.27, commit d52e355daa09f17ce64819122cb067b8a2ee0d4b
Origin: https://github.com/libusb/libusb/releases/tag/v1.0.27
Source SHA-256: ffaa41d741a8a3bee244ac8e54a72ea05bf2879663c098c82fc5757853441575

The complete release archive and COPYING are included. Per-file copyright
notices are retained in the original source. The production binary has no
libusb source patches. replacement-probe.patch is for the local test only.

Build on Windows with PowerShell and Android NDK r27c (27.2.12479018):
  ./build-libusb.ps1 -Ndk $ndk -Archive ./libusb-1.0.27.tar.bz2 -Output ./arm64

Expected production Android ARM64 library SHA-256:
  e844b888b64a6b0165e2009db0cf70ea9111e3809f2615d33caced513eb04c40

Run python -B ./replace-libusb-in-apk.py --help for local replacement
of the shared library in an APK you already have. The tool requires a local
signing keystore and does not include or acquire any QHY material.


ZWO SDK USB path (libusb 1.0.29)
================================
The ZWO driver uses lib/arm64-v8a/libusb-1.0.so, distinct from the QHY
libusb1.0.so. The complete upstream v1.0.29 source is bundled as
libusb-v1.0.29.zip, including the COPYING file and author notices.
Upstream tag: https://github.com/libusb/libusb/tree/v1.0.29
Use build-libusb-zwo.ps1 with Android NDK r27c and a new output directory.
The build produces the same SONAME; build paths or compiler options can make
the result byte-different from the binary shipped in the reviewed app.
Use replace-libusb-in-apk.py with --component zwo for this library.
Keep the other arguments as in the QHY example. This replaces only the ZWO
library, aligns the APK and signs it using a key that you control. A different
key cannot update the officially signed application in place.
