# 対応カメラ・Quest一覧

[English](COMPATIBILITY_EN.md)

## カメラ

同梱Android ARM64 SDKの実行時版は26.6.8.12です。USB ID、モデル文字列、内包FWは識別の根拠です。RAW16は既知の機種・ピクセル配置とSDKの能力判定を必要とします。

| カメラ／系列 | 0.2.9.1の分類 | RAW8／RAW16／表示 | USB RAM FW転送 |
|---|---|---|---|
| QHY5III585C | Quest 3との実機動作確認済み | RAW8 LIVE、カラー／モノクロ表示、能力判定付きのRAW16保存 | 1618:0585 → 1618:0586を実機確認済み |
| QHY5III585M | 試験プロファイル、実機未確認。現行版ではSDK版条件でLIVEを拒否 | RAW8・RAW16未確認。モノクロ候補 | 585系列のUSB経路を共有。許可は系列単位で、585M実機は未確認 |
| QHY5III462M／QHY5III678M | Runtime限定の試験プロファイル、実機未確認。現行版ではSDK版条件でLIVEを拒否 | ソース上にRAW8試験経路。撮像未確認、RAW16の対象外。モノクロ候補 | Runtime 1618:0463／1618:0679。アプリからBoot FW転送は行わない |
| QHY5III174／178／200／290／568系列 | USB・SDK識別候補。Runtime試験プロファイルは実機未確認 | RAW8・カラー／モノクロ・RAW16未確認。現行版ではSDK版条件でLIVEを拒否 | Runtime 0175／0179／0201／0291／0569（VID 1618）。Boot転送は行わない |
| QHY5II、その他のQHY | QHY5IIは観測のみ。その他はSDK識別情報が存在する場合も、今回の確認済み撮像経路の対象外 | 未検証または利用不可 | 対応経路なし |
| ZWO ASI、ToupCam、Player One、一般UVC | 現行版は非対応 | 利用不可 | 利用不可 |

基準機以外の試験撮像では、実測SDK版をプロファイル表に残る24.11.20.16と比較します。同梱26.6.8.12ではこの条件で試験撮像を拒否します。既知のQHY5III585Cは基準機経路を使用して個別能力を判定します。実機確認済みの組み合わせ以外はUSB認識だけで判断せず、診断レポートをご利用ください。 [機種プロファイル表](../app-source/config/usb-camera-profiles.json) [試験撮像の条件](../app-source/app/src/main/java/com/jun1wata/astrocameravr/CameraCapabilities.java)

## Quest

| Quest | Windows Installerによる導入 | アプリ実機動作 | 確認範囲 |
|---|---|---|---|
| Meta Quest 2 | 確認済み | 確認済み | QHY5III585Cとの撮像も実機確認済み |
| Meta Quest 3 | 確認済み | 確認済み | QHY5III585Cとの撮像も実機確認済み |
| Meta Quest 3S | 確認済み | 確認済み | QHY5III585Cとの撮像も実機確認済み |
| Meta Quest Pro・その他 | 実機未確認 | 実機未確認 | ― |

Quest 2とQuest 3SのFPS、CPU負荷、メモリ使用量、長時間撮像、RAW16保存などの機能別結果は未確認です。QHYカメラの確認済み組み合わせは上の表を参照してください。

[既知の制限](LIMITATIONS_JA.md) [カメラ互換性報告](https://github.com/jun1wata/Astro-Camera-VR/issues/new?template=camera_compatibility.yml)
