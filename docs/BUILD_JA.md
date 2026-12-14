# 開発者向けビルド手順

Windows PowerShell 5.1で `./gui/build.ps1 -OutputDirectory <別作業フォルダー>` を実行する。Windows標準.NET FrameworkのC#コンパイラを使い、検証DLLとPowerShellエンジンを単一EXEに格納する。

独立Androidビルドで29件を含む来歴確認済みファイルを使用する。APKの外部配布条件はリリース審査で扱う。開発環境はJDK 17／Gradle 9.1.0／Android Platform 36／Build Tools 36.0.0／CMake 3.22.1／NDK r27c。QHY SDKは `app-source/config/qhy-sdk.json` の公式URLから取得してZIPと対象メンバーを照合し、アプリソースの外部に所定名で展開する。公式libusbは[対応ソースキット](../libusb-source-kit/README-source-kit.txt)から同一NDKで生成する。 `JAVA_HOME`、`ANDROID_HOME`、`ASTRO_ANDROID_NDK`、`ASTRO_ANDROID_LIBUSB`、`ASTRO_CAMERA_DEPENDENCIES` を設定する。

```powershell
gradle -p app-source -Pandroid.dexingNumberOfBuckets=12 --dependency-verification strict :app:assembleRelease :app:lintRelease
python -B app-source/tools/verify_payload.py <unsigned.apk> app-source/config/apk-payload.v89-review.lock.json
```

製品版は未署名で生成する。開発用debugは :app:assembleDebug を使い、旧0.2.9.1の検証台帳は config/apk-payload.lock.json に保全している。

ローカル版の開発者用旧Installer 1.0.6.4には固定ツール取得・検証手順が保全されている。同梱の信頼設定は公開証明書の指紋を保持する。秘密鍵は収録しない。ローカルAndroidビルドを導入する場合は、分離した試験環境で別途署名を行う。

## ZWOのローカルビルド入力

[公式SDK](https://www.zwoastro.com/software/product-sdk/)の親ZIPと、独立ビルドしたAndroid ARM64用libusb 1.0.29を用意します。下記でハッシュを照合し、ASTRO_ASI_SDKを生成先に設定します。SDKバイナリはソースに含めません。

~~~powershell
python app-source/tools/prepare_asi_sdk.py <ZWO-SDK.zip> <libusb-1.0.so> <external-asi-input-directory>
~~~

ZWO側のUSBライブラリと対応する完全なソース、差し替え手順は[libusbソースキット](../libusb-source-kit/README-source-kit.txt)を参照してください。

公式公開物の libusb-source-kit.zip には、対応ソースに加えてビルド入力の照合用Android ARM64バイナリ（reference-android-arm64/libusb-1.0.so）が入ります。ZWO SDK本体とは別のlibusbです。
