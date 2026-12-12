# Astro Camera VR

<a href="https://github.com/jun1wata/Astro-Camera-VR/releases/latest/download/Astro-Camera-VR-Installer.exe"><img src="https://img.shields.io/badge/Windows%20Installer%E3%82%92%E3%83%80%E3%82%A6%E3%83%B3%E3%83%AD%E3%83%BC%E3%83%89-0078D4?style=for-the-badge" alt="Windows Installerをダウンロード（.exe）" height="36"></a>

**[Windows Installerをダウンロード（.exe）](https://github.com/jun1wata/Astro-Camera-VR/releases/latest/download/Astro-Camera-VR-Installer.exe)** · Windows 11 x64 · 無料 · 約87 KB

1. InstallerのEXEをPCにダウンロードします。取得するファイルはこの1本だけです。
2. QuestとPCをUSBデータケーブルでつなぎます。
3. Installerを起動すると、PC保護の警告が出ますが、詳細情報ボタンを押し、実行ボタンを表示させて、押します。
4. インストーラーの画面が出たら、 **インストール** を選びます。
5. インストールが完了すると、PCの画面に従って､quest画面で、USB接続とアプリの実行を許可などを行うと、Astro Camera VR の画面が、QuestのVR空間に現れます。

初回は[インストール説明書](docs/INSTALL_JA.md)に沿って、Questの開発者モードとUSBデバッグを準備してください。

[English](README.md) · [操作マニュアル](docs/USER_GUIDE_JA.md) · [インストール説明書](docs/INSTALL_JA.md)

## 1. 概要

Astro Camera VRは、USB接続したQHYCCD製天体撮影カメラの画像を VRゴーグルMeta QuestのVR空間に表示します。天体撮影用カメラとQuestをUSBで直接接続するので、ASIAir、SynLinkのようなコントロールボックスや PCは不要です。PCはアプリの導入・更新時のみ使用します。観測中は、カメラのLIVE画像をQuestのVR空間に表示された大画面で鮮明に見ることができます。特に太陽下の眩しい環境で、太陽Hα像などを詳細に観測するために開発しました。

![望遠鏡の横にAstro Camera VRのLIVE画面を表示したQuest内の視界](images/quest_vrimage.jpeg)

*Questを通して見える実際の太陽Hα画像の一例です。パススルーで映っている周囲の風景に VR表示された Astro Camera VRの大画面が見えています。*

## 2. 主な特徴

- Quest上で、画像LIVE表示と撮影条件、画像表示設定
- RAW＋PNG静止画保存。対象機種の条件を満たす場合に16ビット保存
- 保存画像の閲覧、診断レポート出力、カメラ互換性報告
- Windows Installerで、Questに簡単に導入可能

## 3. 対応機器・動作環境

実機確認済み機材は、 **Meta Quest 2, 3, 3s ＋ QHY5III585C** のみです。QHY SDKの機種対応状況から接続できる機種は対応表を参照してください。 [対応機種一覧](docs/COMPATIBILITY_JA.md)　インストーラーは、 **Windows 11 x64** で動作確認しています。Meta Quest2、Quest3/3sで動作確認しています。

## 4. 必要な機材

実機確認済みのQuestとQHYカメラ、USBデータ通信ケーブルを用意します。安定動作のためには、給電対応ハブと外部電源を使用します。初回導入にはWindows 11 x64 PCとインターネット接続が必要です。

![Quest、天体撮影カメラ、USBハブ、電源アダプターとケーブル](images/system_image.jpg)

*システム構成例。使用機材に合ったUSBハブと給電機器を用意してください。*

## 5. Questの事前準備

Meta Horizonモバイルアプリで設定済みのQuestの設定で、開発者モードを有効にします。PCへUSBデータ通信ケーブルで接続し、QuestのUSBデバッグを許可します。

## 6. Windows Installerによるインストール

先ず、QuestとPCをUSB接続します。**[Astro-Camera-VR-Installer.exe](https://github.com/jun1wata/Astro-Camera-VR/releases/latest/download/Astro-Camera-VR-Installer.exe)** を取得します。起動して **インストール** を選びます。Installerが動作すると、GitHubからAPKを取得し、必要に応じてGoogle公式Platform-Toolsを取得します。APKのハッシュと署名証明書を検証して導入します。100%と完了画面を確認し **終了** を押します。Questを接続せず取得だけ行う場合は **APKのダウンロードのみ** を選びます。 [インストール説明書](docs/INSTALL_JA.md)

## 7. QHYカメラの接続

導入完了後にPCとQuestを接続しているUSBケーブルを外します。QHYカメラをQuestへ接続すると、Quest画面にUSBへのアクセス許可、カメラを接続した時の対象アプリ名がでますので、許可や選択をしてください。アプリの起動は、 **ライブラリ → 提供元不明（Unknown Sources）** からAstro Camera VRを開きます。 [Meta公式手順](https://developers.meta.com/vr/documentation/android-apps/enable-developer-mode/)を押します。必要に応じてUSBハブ経由で給電してください。

## 8. 基本操作

アプリ画面の接続ボタンを押して、LIVE画像を待ちます。**ROI**、 **モノクロ**、 **カラー** を切り替えられます。右側の操作パネルで、撮影設定と表示設定がリアルタイムで行えます。終了時は、カメラを外す前に **切断** を押します。 [操作マニュアル](docs/USER_GUIDE_JA.md)

![日本語のLIVE操作パネルと太陽像](images/screen_shot_jp.jpeg)
**LIVE画像は、右コントローラーのトリガーで指定した青十字マークを中心に、ジョイスティックの上方向で拡大、下方向で縮小ができます。**
*LIVE画面の例。撮像条件と画像表示の設定が可能です。*

## 9. 撮像パラメータ

露出の単位はµs（マイクロ秒）です。スライダーでリアルタイムで、露出とゲインを調整し、オフセットは数欄に入力します。USB Trafficで、フレームレート、CPU使用率を調整します。変更に伴いLIVEが一時停止・再開する場合があります。明るさ、コントラスト、表示Gammaでリアルタイムに表示を調整します。 [設定範囲と操作](docs/USER_GUIDE_JA.md)

## 10. 画像保存

**RAW⁺PNG保存** の **８ビット**、または **１６ビット** を選びます。16ビット保存後は取得が終わりRAW8 LIVEへ復帰するまで待ちます。切断後に **保存画像** を開いて閲覧します。 [保存と閲覧](docs/USER_GUIDE_JA.md)

## 11. 診断・互換性報告

**診断** で英文レポートを確認し、コピーまたはTXT・JSONで保存します。**GitHubに報告** でブラウザーを開き、必要に応じてGitHubにログインして投稿します。自由記入欄、ログや添付に個人情報がないか確認してください。 [診断報告先](https://github.com/jun1wata/Astro-Camera-VR/issues/new)

## 12. アップデート方法

QuestをPCへ接続して **アップデート** を選びます。同じ正式証明書の新版はAndroidの上書き更新を使い、同一版は最新版として処理を省略します。異なる署名の版から切り替える際には確認画面が出ます。了承して入れ替えると、設定や保存画像が失われる場合があります。 [更新と入れ替え](docs/INSTALL_JA.md)

## 13. トラブルシューティング

Questに、アプリが表示されない場合は開発者モード、USBデータ通信、USBデバッグの許可を確認します。APK検証に失敗したらReleasesから再取得し、公開SHA-256を確認します。LIVEが止まったら切断し、USBと給電を確認して機器が使える状態で再接続します。 [トラブルシューティング](docs/INSTALL_JA.md)

## 14. 使用上の注意・既知の制限

Questのバッテリー、発熱、USB給電に注意してください。異常発熱、急な電池低下、給電不安定、画像停止が起きたら撮像を中止します。長時間の連続動作は確認範囲に限りがあります。太陽観測には安全な専用光学系と、光学系の前面に固定した適切な太陽観測用フィルターを使用してください。Questで画像を見る方式でも光学系の安全確認は必要です。 [既知の制限](docs/LIMITATIONS_JA.md) [NASAの太陽観測安全情報](https://science.nasa.gov/eclipses/safety/)

## 15. ソースコードとビルド方法

GitHubの **Code → Download ZIP** で取得できるのはソースコードです。アプリの導入にはInstallerのEXEを使います。

Androidソースはapp-source/、Windows Installerはgui/、installer/、scripts/、verification/にあります。通常導入では完成APKを使うため開発環境は不要です。 [開発者向けビルド手順](docs/BUILD_JA.md)

## 16. ライセンス

本プロジェクトの独自コードはMIT Licenseです。 [LICENSE](LICENSE)

## 17. 第三者ライセンス

無償の完成APKは、QHYCCDの許諾を得て公式SDKと内包ファームウェアを収録します。これらにはそれぞれの権利条件が適用されます。**ライセンス → QHYCCD SDK** で旧Express Logic ThreadXの表示を確認できます。Releasesでlibusbの対応ソースと交換手順を提供します。 [第三者通知](THIRD_PARTY_NOTICES.md) [libusbの交換・再署名](docs/LIBUSB_REPLACEMENT_JA_EN.md)

## 18. 謝辞・著作権

Quest、カメラ、Windows Installerの動作確認に協力いただいた方々に感謝します。Copyright (c) 2026 Junichi Watanabe.
