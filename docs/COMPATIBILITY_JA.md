# Astro Camera VR 対応カメラ・Quest一覧

[English](COMPATIBILITY_EN.md) · [READMEに戻る](../README_JA.md)

## QHY

| カメラ | LIVE | 静止画 | SSDへのSER録画 |
| --- | :---: | :---: | :---: |
| QHY5III585C | ○ | ○ | ○ |
| QHY5III585M | △ | △ | △ |
| QHY5III462M / 678M | △ | △ | △ |
| QHY5III462C / 678C | △ | △ | △ |
| QHY5III174C / 174M、178C / 178M、200M、290C / 290M、568C / 568M | △ | △ | △ |
| QHY5II・一覧にないQHY機種 | × | × | × |

QHY5III585CはQuest 3で8／16ビットの静止画・SER、Quest 2・3Sではv71で16ビットの静止画・SERを確認済みです。

## ZWO ASI

| カメラ | LIVE | 静止画 | SSDへのSER録画 |
| --- | :---: | :---: | :---: |
| ASI533MC Pro | ○ | ○ | ○ |
| ASI290MM Mini | ○ | ○ | ○ |
| ASI120MM Mini | ○ | △ | △ |
| ASI120MM-S、ASI120MC-S、ASI174MM Mini、ASI220MM Mini | △ | △ | △ |
| ASI178MM、ASI178MC、ASI224MC、ASI290MM、ASI290MC | △ | △ | △ |
| ASI462MM、ASI462MC、ASI585MC、ASI662MC、ASI678MM、ASI678MC | △ | △ | △ |
| ASI183MM Pro、ASI183MC Pro、ASI294MM Pro、ASI294MC Pro、ASI533MM Pro、ASI585MC Pro | △ | △ | △ |
| ASI2400MC Pro、ASI2600MM Pro、ASI2600MC Pro、ASI6200MM Pro、ASI6200MC Pro | △ | △ | △ |

**○ 確認済み　△ 動作可能（実機未確認）　× 対応外**

△は試せる機種・機能で、動作保証ではありません。

△は、今回の[ZWO公式Android SDK](https://www.zwoastro.com/software/product-sdk/)のARM64ライブラリに型番がある実機試験候補です。Questでの認識・撮影は未確認です。表にない型番は未判定です。

ZWOの○はQuest 3での結果です。ASI120MM Miniは16ビットLIVEのみ確認済みです。Quest 2・3SでのZWO撮影は未確認です。

## 既知の制限

- QHY5III585Cの2892×2180・8ビットSERでは、書き込みドロップが出ることがあります。
- ASI533MC Proの16ビットは大きなROIで減速します。速度重視ならまず2560×2560以下をお試しください。
- Quest Proは未確認です。SVBONY、Player One、ToupCam、一般のUSBウェブカメラ、Canon／Sonyのミラーレスはこの版の対象外です。

[カメラ互換性を報告する](https://github.com/jun1wata/Astro-Camera-VR/issues/new?template=camera_compatibility.yml) · [既知の制限](LIMITATIONS_JA.md) · [開発者向けの機種識別資料](../app-source/config/usb-camera-profiles.json)
