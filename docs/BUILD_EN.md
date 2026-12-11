# Developer build guide

Build the lightweight Windows x64 installer with Windows PowerShell 5.1:

```powershell
.\gui\build.ps1 -OutputDirectory C:\path\to\installer-output
```

The script uses the Windows .NET Framework C# compiler, embeds the reviewed engine files, and emits a single EXE. The supplied trust file pins the official public certificate. It contains no private signing key. A local Android build requires separate signing for isolated testing. Test fixtures use a detached test process; they are absent from the EXE.

The Android tree contains the reviewed project files. For a local APK build, use the SDK and native inputs named in `app-source/config/qhy-sdk.json`, Google NDK r27c, JDK 17 and Gradle 9.1.0. Keep the dependencies directory outside the application tree. Set `ANDROID_HOME`, `ASTRO_ANDROID_NDK`, `ASTRO_ANDROID_LIBUSB`, and `ASTRO_CAMERA_DEPENDENCIES`. Build the unsigned production APK with `gradle -p app-source -Pandroid.dexingNumberOfBuckets=12 --dependency-verification strict :app:assembleRelease :app:lintRelease`. Verify it with `python -B app-source/tools/verify_payload.py <unsigned.apk> app-source/config/apk-payload.release.lock.json`. Use `:app:assembleDebug` for development. The previous 0.2.9.1 verification lock remains in `config/apk-payload.lock.json`. Obtain QHY files from the official link pinned in the SDK lock. See [Japanese build guide](BUILD_JA.md) and [libusb source kit](../libusb-source-kit/README-source-kit.txt).
