# libusb交換と利用者署名 / Replacing libusb and signing a local APK

1. 既存の対応ソースキットを取得し、COPYINGと出典・SHA-256を確認する。互換性を保ったAndroid ARM64、API 30、SONAME `libusb1.0.so` の共有ライブラリをNDK r27cで再ビルドする。
2. `replace-libusb-in-apk.py --help` を参照し、手元のAPK、生成した共有ライブラリ、Android Build Tools、LLVMツール、利用者自身のパスワード保護PKCS#12とエイリアス、専用出力パスを指定する。署名パスワードは署名ツールのプロンプトで入力する。APKの整列、署名、交換対象以外の内容一致を確認する。
3. 既存アプリと異なる署名のため分離された端末を使用する。正式鍵は不要。試験ではロードしたlibusbのSHA-256と、接続、短いRAW8 LIVE、正常切断を確認する。改変をデバッグする場合はアプリ診断、Androidのプロセス・ライブラリマッピング、共有ライブラリのエクスポートを照合する。

1. Obtain the matching source kit and check its COPYING, origin and hashes. Build a compatible Android ARM64 shared object using NDK r27c, API 30 and SONAME libusb1.0.so.
2. Use the replacement script with your local APK, the compatible shared object, Android Build Tools, LLVM tools, your own password-protected PKCS#12 key and a separate output path. Enter passwords at the signer prompt. Check alignment, the signature and the unchanged payload entries.
3. Use an isolated headset when the installed app uses another certificate. You do not need the release signing key. Verify the library hash and connection, short RAW8 live capture and normal disconnect. App diagnostics, process library mappings and symbol comparisons can help debug the modified library.


## ZWO側 libusb 1.0.29 / ZWO USB library

ZWO系統のAPK内ファイルは lib/arm64-v8a/libusb-1.0.so です。QHY側の libusb1.0.so とは別です。対応ソースは同梱の libusb-v1.0.29.zip です。build-libusb-zwo.ps1 で再ビルドしたライブラリを、replace-libusb-in-apk.py の --component zwo で差し替えられます。

The ZWO USB path uses lib/arm64-v8a/libusb-1.0.so, separate from the QHY library named libusb1.0.so. The source kit includes libusb-v1.0.29.zip. Run build-libusb-zwo.ps1 to build the compatible library and pass --component zwo to replace-libusb-in-apk.py to replace only that entry.
