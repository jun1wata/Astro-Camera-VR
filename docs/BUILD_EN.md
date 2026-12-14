# Developer build guide

Build the lightweight Windows x64 installer with Windows PowerShell 5.1:

```powershell
.\gui\build.ps1 -OutputDirectory C:\path\to\installer-output
```

The script uses the Windows .NET Framework C# compiler, embeds the reviewed engine files, and emits a single EXE. The supplied trust file pins the official public certificate. It contains no private signing key. A local Android build requires separate signing for isolated testing. Test fixtures use a detached test process; they are absent from the EXE.

The Android tree contains the reviewed project files. For a local APK build, use the SDK and native inputs named in `app-source/config/qhy-sdk.json`, Google NDK r27c, JDK 17 and Gradle 9.1.0. Keep the dependencies directory outside the application tree. Set `ANDROID_HOME`, `ASTRO_ANDROID_NDK`, `ASTRO_ANDROID_LIBUSB`, and `ASTRO_CAMERA_DEPENDENCIES`. Build the unsigned production APK with `gradle -p app-source -Pandroid.dexingNumberOfBuckets=12 --dependency-verification strict :app:assembleRelease :app:lintRelease`. Verify it with `python -B app-source/tools/verify_payload.py <unsigned.apk> app-source/config/apk-payload.v89-review.lock.json`. Use `:app:assembleDebug` for development. The previous 0.2.9.1 verification lock remains in `config/apk-payload.lock.json`. Obtain QHY files from the official link pinned in the SDK lock. See [Japanese build guide](BUILD_JA.md) and [libusb source kit](../libusb-source-kit/README-source-kit.txt).

## ZWO inputs for local builds

Obtain the outer ZIP from the [official SDK page](https://www.zwoastro.com/software/product-sdk/) and the independently built Android ARM64 libusb 1.0.29. Run the following and point ASTRO_ASI_SDK to the output directory. SDK binaries are not part of the source.

~~~powershell
python app-source/tools/prepare_asi_sdk.py <ZWO-SDK.zip> <libusb-1.0.so> <external-asi-input-directory>
~~~

For the complete corresponding source and the replacement workflow for the separate ZWO USB library, see the [libusb source kit](../libusb-source-kit/README-source-kit.txt).

The release libusb-source-kit.zip contains the corresponding source and the reference Android ARM64 build input (reference-android-arm64/libusb-1.0.so). This is libusb, not the ZWO SDK itself.
