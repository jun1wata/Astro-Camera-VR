using System;
using System.Collections;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Windows.Forms;

namespace AstroInstaller
{
    internal sealed class InstallerForm : Form
    {
        private static readonly Color Navy = Color.FromArgb(17, 34, 54);
        private static readonly Color Ink = Color.FromArgb(18, 37, 54);
        private static readonly Color Muted = Color.FromArgb(68, 88, 105);
        private static readonly Color Accent = Color.FromArgb(0, 110, 103);
        private static readonly Color Canvas = Color.FromArgb(240, 245, 248);
        private readonly Engine engine;
        private readonly Label title, description, questTitle, questValue, questHint, phaseTitle, phaseValue,
                               percent, resolution, actionNote, sidebarTitle, sidebarHint, logTitle, space;
        private readonly Button install, update, build, refresh, cancel, retry, openLogs, openApk;
        private readonly ProgressBar progress;
        private readonly TextBox log;
        private readonly Button japanese, english;
        private bool ja, busy;
        private string questState = "unknown", questModel = "", currentPhase = "idle", lastAction, apkPath;
        private string capacity, result, installedVersion, releaseVersion;
        private readonly FlowLayoutPanel actions, taskButtons;

        internal InstallerForm(Engine engine, string preferredLanguage)
        {
            this.engine = engine;
            ja = preferredLanguage == null ? System.Globalization.CultureInfo.CurrentUICulture.TwoLetterISOLanguageName == "ja"
                                           : preferredLanguage == "ja";
            Text = "Astro Camera VR Installer";
            StartPosition = FormStartPosition.CenterScreen;
            ClientSize = new Size(960, 700);
            MinimumSize = new Size(890, 690);
            AutoScaleMode = AutoScaleMode.Dpi;
            Font = new Font("Yu Gothic UI", 10f);
            BackColor = Canvas;

            var shell = Grid(2, 1);
            shell.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 226));
            shell.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
            Controls.Add(shell);

            var left = Grid(1, 8);
            left.BackColor = Navy;
            left.ForeColor = Color.White;
            left.Padding = new Padding(20, 22, 20, 16);
            Heights(left, 42, 31, 10, -1, 30, 43, 23, 34);
            left.Controls.Add(Label("Astro Camera VR", 16, Color.White, true), 0, 0);
            sidebarHint = Label("", 9, Color.FromArgb(189, 207, 222), false);
            left.Controls.Add(sidebarHint, 0, 1);
            sidebarTitle = Label("", 10, Color.FromArgb(189, 207, 222), true);
            left.Controls.Add(sidebarTitle, 0, 4);
            openLogs = Button(Color.FromArgb(32, 55, 79), Color.White);
            openLogs.TextAlign = ContentAlignment.MiddleLeft;
            left.Controls.Add(openLogs, 0, 5);
            left.Controls.Add(Label("Language / 表示言語", 9, Color.FromArgb(189, 207, 222), false), 0, 6);
            var languages = Grid(2, 1);
            languages.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 50));
            languages.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 50));
            japanese = Button(Navy, Color.White);
            english = Button(Navy, Color.White);
            japanese.Text = "日本語";
            english.Text = "English";
            japanese.Margin = new Padding(0, 3, 3, 0);
            english.Margin = new Padding(3, 3, 0, 0);
            languages.Controls.Add(japanese, 0, 0);
            languages.Controls.Add(english, 1, 0);
            left.Controls.Add(languages, 0, 7);
            shell.Controls.Add(left, 0, 0);

            var main = Grid(1, 8);
            main.Padding = new Padding(28, 21, 27, 17);
            Heights(main, 51, 32, 57, 130, 168, 34, -1, 30);
            title = Label("", 24, Ink, true);
            description = Label("", 9, Muted, false);
            main.Controls.Add(title, 0, 0);
            main.Controls.Add(description, 0, 1);
            actions = new FlowLayoutPanel { Dock = DockStyle.Fill, Margin = Padding.Empty, WrapContents = false };
            install = Button(Accent, Color.White);
            update = Button(Color.White, Ink);
            build = Button(Color.White, Ink);
            foreach (var item in new[] { install, update, build })
            {
                item.Dock = DockStyle.None;
                item.Size = new Size(164, 44);
                item.Margin = new Padding(0, 4, 9, 0);
                actions.Controls.Add(item);
            }
            build.Width = 177;
            main.Controls.Add(actions, 0, 2);

            var questCard = Grid(2, 3);
            questCard.BackColor = Color.White;
            questCard.Padding = new Padding(15, 6, 14, 7);
            questCard.Margin = new Padding(0, 0, 0, 10);
            questCard.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
            questCard.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 122));
            Heights(questCard, 24, 26, 55);
            questTitle = Label("", 9, Muted, true);
            questValue = Label("", 13, Ink, true);
            questHint = Label("", 9, Muted, false);
            questHint.AutoEllipsis = false;
            refresh = Button(Color.FromArgb(229, 240, 242), Ink);
            questCard.SetRowSpan(refresh, 2);
            questCard.Controls.Add(questTitle, 0, 0);
            questCard.Controls.Add(questValue, 0, 1);
            questCard.Controls.Add(questHint, 0, 2);
            questCard.SetColumnSpan(questHint, 2);
            questCard.Controls.Add(refresh, 1, 0);
            main.Controls.Add(questCard, 0, 3);

            var progressCard = Grid(2, 5);
            progressCard.BackColor = Color.White;
            progressCard.Padding = new Padding(15, 6, 14, 7);
            progressCard.Margin = new Padding(0, 0, 0, 10);
            progressCard.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
            progressCard.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 78));
            Heights(progressCard, 24, 28, 14, 40, 40);
            phaseTitle = Label("", 9, Muted, true);
            phaseValue = Label("", 12, Ink, true);
            resolution = Label("", 9, Muted, false);
            resolution.AutoEllipsis = false;
            percent = Label("0%", 11, Muted, true);
            percent.TextAlign = ContentAlignment.MiddleRight;
            progress = new ProgressBar { Dock = DockStyle.Fill, Style = ProgressBarStyle.Continuous, Margin = new Padding(1, 0, 1, 4),
                                        AccessibleName = "Progress / 進捗" };
            taskButtons = new FlowLayoutPanel { Dock = DockStyle.Fill, WrapContents = false, Margin = Padding.Empty,
                                               FlowDirection = FlowDirection.RightToLeft };
            cancel = Button(Color.FromArgb(239, 244, 247), Ink);
            retry = Button(Color.FromArgb(229, 240, 242), Ink);
            openApk = Button(Color.FromArgb(229, 240, 242), Ink);
            foreach (var item in new[] { cancel, retry, openApk })
            {
                item.Dock = DockStyle.None;
                item.Size = new Size(125, 33);
                item.Margin = new Padding(5, 3, 0, 0);
                taskButtons.Controls.Add(item);
            }
            progressCard.Controls.Add(phaseTitle, 0, 0);
            progressCard.Controls.Add(phaseValue, 0, 1);
            progressCard.Controls.Add(percent, 1, 1);
            progressCard.Controls.Add(progress, 0, 2);
            progressCard.SetColumnSpan(progress, 2);
            progressCard.Controls.Add(resolution, 0, 3);
            progressCard.SetColumnSpan(resolution, 2);
            progressCard.Controls.Add(taskButtons, 0, 4);
            progressCard.SetColumnSpan(taskButtons, 2);
            main.Controls.Add(progressCard, 0, 4);

            logTitle = Label("", 10, Ink, true);
            main.Controls.Add(logTitle, 0, 5);
            log = new TextBox { Dock = DockStyle.Fill, Multiline = true, ReadOnly = true, ScrollBars = ScrollBars.Vertical,
                                BackColor = Color.White, ForeColor = Ink, BorderStyle = BorderStyle.FixedSingle,
                                Font = new Font("Consolas", 9f), Margin = new Padding(0, 0, 0, 6), MaxLength = 0,
                                AccessibleName = "Installer log / 処理ログ" };
            main.Controls.Add(log, 0, 6);
            var note = Grid(2, 1);
            note.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 68));
            note.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 32));
            actionNote = Label("", 9, Muted, false);
            space = Label("", 9, Muted, false);
            space.TextAlign = ContentAlignment.MiddleRight;
            note.Controls.Add(actionNote, 0, 0);
            note.Controls.Add(space, 1, 0);
            main.Controls.Add(note, 0, 7);
            shell.Controls.Add(main, 1, 0);

            install.Click += async (sender, args) => await Start("all");
            update.Click += async (sender, args) => await Start("update-all");
            build.Click += async (sender, args) => await Start("download-only");
            retry.Click += async (sender, args) => { if (lastAction != null) await Start(lastAction); };
            refresh.Click += async (sender, args) => await Start("quest-status");
            openLogs.Click += (sender, args) => OpenFolder(Path.Combine(engine.Workspace, "logs"));
            openApk.Click += (sender, args) => { if (apkPath != null) OpenFolder(Path.GetDirectoryName(apkPath)); };
            cancel.Click += (sender, args) => engine.Cancel();
            japanese.Click += (sender, args) => SetLanguage("ja");
            english.Click += (sender, args) => SetLanguage("en");
            FormClosing += delegate(object sender, FormClosingEventArgs args)
            {
                if (!busy) return;
                args.Cancel = true;
                engine.Cancel();
            };
            SetLanguage(ja ? "ja" : "en");
        }

        internal void SetLanguage(string code)
        {
            ja = code == "ja";
            SetLanguageButton(japanese, ja);
            SetLanguageButton(english, !ja);
            sidebarHint.Text = "WINDOWS  •  1.0.7.4";
            sidebarTitle.Text = L("サポート", "Support");
            openLogs.Text = L("ログフォルダーを開く", "Open log folder");
            title.Text = L("Quest にインストール", "Install on Quest");
            description.Text = L("Astro Camera VR の正式配布版を取得して、Quest に導入します。", "Download the official Astro Camera VR release and install it on your Quest.");
            install.Text = L("インストール", "Install");
            update.Text = L("アップデート", "Update");
            build.Text = L("APKのダウンロードのみ", "Download APK Only");
            questTitle.Text = L("Quest の接続", "QUEST CONNECTION");
            refresh.Text = L("接続を確認", "Check connection");
            phaseTitle.Text = L("処理の進捗", "PROGRESS");
            cancel.Text = L("キャンセル", "Cancel");
            retry.Text = L("再試行", "Retry");
            openApk.Text = L("APK を表示", "Show APK");
            logTitle.Text = L("処理ログ", "Activity log");
            DisplayRelease();
            space.Text = capacity ?? L("Windows 11 x64", "Windows 11 x64");
            DisplayQuest();
            phaseValue.Text = result ?? PhaseName(currentPhase);
            UpdateControls();
        }

        private async Task Start(string command)
        {
            if (busy) return;
            var statusOnly = command == "quest-status";
            if (!statusOnly)
            {
                lastAction = command;
                result = null;
                resolution.Text = "";
                SetPhase("idle", 0);
                log.Clear();
            }
            busy = true;
            UpdateControls();
            string error = null;
            string errorCode = null;
            bool verifiedApk = false;
            bool completedInstall = false;
            var installation = command == "all" || command == "update-all" || command == "install";
            string outcome = null;
            try
            {
                var exit = await engine.Run(command, ja ? "ja" : "en", new string[0], new string[0], payload =>
                {
                    if (IsDisposed) return;
                    BeginInvoke(new Action(delegate
                    {
                        var type = Engine.Value(payload, "type");
                        switch (type)
                        {
                            case "quest":
                                questState = Engine.Value(payload, "state");
                                questModel = Engine.Value(payload, "model");
                                installedVersion = Engine.Value(payload, "version");
                                DisplayQuest();
                                break;
                            case "phase":
                                var value = 0;
                                int.TryParse(Engine.Value(payload, "percent"), out value);
                                SetPhase(Engine.Value(payload, "phase"), value);
                                break;
                            case "capacity":
                                long bytes;
                                if (long.TryParse(Engine.Value(payload, "bytes"), out bytes))
                                {
                                    capacity = L("必要空き容量 約 ", "Free space needed ~") + (bytes / 1e9).ToString("0.0") + " GB";
                                    space.Text = capacity;
                                }
                                break;
                            case "error":
                                errorCode = Engine.Value(payload, "code");
                                error = ErrorText(errorCode);
                                break;
                            case "apk":
                                apkPath = Engine.Value(payload, "path");
                                releaseVersion = Engine.Value(payload, "version");
                                DisplayRelease();
                                verifiedApk = true;
                                break;
                            case "log":
                                if (!statusOnly) AppendLog(Engine.Value(payload, "message"));
                                break;
                            case "release":
                                releaseVersion = Engine.Value(payload, "version");
                                DisplayRelease();
                                break;
                            case "complete":
                                outcome = Engine.Value(payload, "outcome");
                                break;
                            case "confirm-adb-terms":
                                var accepted = Consent(L("Google Platform-Tools 利用条件", "Google Platform-Tools terms"),
                                    "https://developer.android.com/tools/releases/platform-tools",
                                    L("Questへの接続用ツールです。Googleの利用条件をご確認ください。",
                                      "Review Google's terms for the tools that connect to your Quest."));
                                engine.Answer(accepted ? "ACCEPT_ADB_TERMS" : "CANCEL");
                                break;
                            case "select-device":
                                object models;
                                payload.TryGetValue("models", out models);
                                SetPhase("selection", progress.Value);
                                engine.Answer(ChooseQuest(models as IEnumerable));
                                break;
                            case "confirm-replace":
                                using (var dialog = ReplacementDialog(Engine.Value(payload, "model")))
                                    engine.Answer(dialog.ShowDialog(this) == DialogResult.OK ? "REPLACE" : "CANCEL");
                                break;
                        }
                    }));
                });
                if (!statusOnly)
                {
                    var wasCancelled = engine.Cancelled || exit == 3;
                    if (wasCancelled)
                    {
                        result = L("キャンセルしました", "Cancelled");
                        resolution.Text = verifiedApk ? L("検証済みAPKは保存済みです。", "The verified APK is saved.") : "";
                    }
                    else if (exit == 0)
                    {
                        completedInstall = outcome == "installed";
                        result = completedInstall ? L("インストールが完了しました", "Installation complete")
                            : outcome == "current" ? L("Questのアプリは最新版です", "Your Quest already has the latest version")
                            : L("APKのダウンロードと検証が完了しました", "APK downloaded and verified");
                        SetPhase("complete", 100);
                    }
                    else
                    {
                        result = L("エラーが発生しました", "Operation failed");
                        resolution.Text = error ?? ErrorText("");
                    }
                    if (exit != 0 && verifiedApk && installation && errorCode != "ADB_UPDATE_MISSING" &&
                        errorCode != "HASH_MISMATCH")
                        lastAction = command == "update-all" ? "update-all" : "install";
                    phaseValue.Text = result;
                }
                else if (exit != 0)
                {
                    questState = "ADB_SERVER";
                    DisplayQuest();
                }
            }
            catch (Exception e)
            {
                result = L("エラーが発生しました", "Operation failed");
                phaseValue.Text = result;
                resolution.Text = ErrorText("");
                AppendLog(e.Message);
            }
            finally
            {
                busy = false;
                UpdateControls();
            }
            if (completedInstall)
                using (var dialog = CompletionDialog())
                    if (dialog.ShowDialog(this) == DialogResult.OK) Close();
        }

        private void SetPhase(string phase, int value)
        {
            currentPhase = phase;
            cancel.Enabled = busy && phase != "install";
            phaseValue.Text = PhaseName(phase);
            progress.Value = Math.Max(0, Math.Min(100, value));
            percent.Text = progress.Value + "%";
        }

        private string PhaseName(string phase)
        {
            switch (phase)
            {
                case "environment": return L("Windows と空き容量を確認", "Checking Windows and free space");
                case "quest": return L("Quest の接続と承認を待機中", "Waiting for Quest and USB approval");
                case "selection": return L("インストール先の選択を待機中", "Waiting for you to choose a Quest");
                case "consent": return L("利用条件の確認を待機中", "Waiting for your confirmation");
                case "replace": return L("アプリの入れ替え確認を待機中", "Waiting for replacement approval");
                case "release": return L("正式配布版を確認中", "Checking the official release");
                case "download": return L("APKをダウンロード中", "Downloading the APK");
                case "adb-start": return L("ADBサーバーを起動しています", "Starting the ADB server");
                case "adb-ready": return L("ADBサーバーの応答を確認しています", "Waiting for the ADB server");
                case "usb-authorization": return L("QuestでUSBデバッグを許可してください", "Allow USB debugging on your Quest");
                case "adb": return L("Questの接続ツールを準備中", "Preparing Quest connection tools");
                case "verify": return L("署名と APK の内容を検証中", "Verifying the signature and APK");
                case "install": return L("Quest へ導入・確認中", "Installing and checking on Quest");
                case "complete": return L("完了しました", "Completed");
                default: return L("操作を選択してください", "Choose an action to begin");
            }
        }

        private static string ShortVersion(string version)
        {
            return string.IsNullOrEmpty(version) ? "" : version.Split('-')[0];
        }

        private void DisplayRelease()
        {
            actionNote.Text = string.IsNullOrEmpty(releaseVersion)
                ? L("配布APKの版は取得時に確認します。", "The APK version is checked when downloading.")
                : L("配布APK ", "Release APK ") + ShortVersion(releaseVersion);
        }

        private void DisplayQuest()
        {
            questValue.ForeColor = questState == "ready" ? Accent : Ink;
            switch (questState)
            {
                case "ready": questValue.Text = questModel + L(" に接続済み", " connected")
                    + (string.IsNullOrEmpty(installedVersion) ? "" : "  •  " + ShortVersion(installedVersion)); break;
                case "tools-needed": questValue.Text = L("初回セットアップ待ち", "Setup required"); break;
                case "ADB_UNAUTHORIZED": questValue.Text = L("USB デバッグの承認待ち", "Awaiting USB debugging approval"); break;
                case "ADB_OFFLINE": questValue.Text = L("Quest がオフライン", "Quest is offline"); break;
                case "ADB_MULTIPLE": questValue.Text = L("複数の Quest を検出", "Multiple Quest headsets detected"); break;
                case "ADB_NO_QUEST": questValue.Text = L("Quest は未接続", "No Quest connected"); break;
                case "ADB_START":
                case "ADB_PORT_CONFLICT":
                case "ADB_VERSION_CONFLICT":
                case "ADB_DEVICES":
                case "ADB_SERVER": questValue.Text = L("接続を確認できません", "Could not check the connection"); break;
                default: questValue.Text = L("接続状態は未確認", "Connection not checked"); break;
            }
            questHint.Text = L(
                "QHYカメラをQuestから取り外し、QuestとPCをUSBデータ通信ケーブルで接続してください。\nQuestにUSBデバッグの確認画面が表示された場合は許可してください。",
                "Disconnect the QHY camera from your Quest and connect your Quest to this PC using a USB data cable.\nIf a USB debugging prompt appears in your headset, allow USB debugging.");
        }

        private string ErrorText(string code)
        {
            switch (code)
            {
                case "HASH_MISMATCH": return L("取得物の検証に失敗しました。公式配布ファイルと既存キャッシュの状態を確認してください。", "A file failed verification. Check the official download and the existing cache.");
                case "DISK_SPACE": return L("PCの空き容量が不足しています。容量を確保して再試行してください。", "Free some disk space on the PC, then retry.");
                case "ADB_NO_QUEST": return L("Quest を接続してから再試行してください。", "Connect your Quest and try again.");
                case "ADB_UNAUTHORIZED": return L("Quest で USB デバッグを許可してから再試行してください。", "Approve USB debugging on the Quest and try again.");
                case "ADB_OFFLINE": return L("Quest を接続し直してください。", "Reconnect your Quest.");
                case "ADB_UPDATE_MISSING": return L("更新対象がありません。「インストール」を選択してください。", "The app is not installed. Choose Install.");
                case "ADB_CAMERA_ISOLATION": return L("撮像を切断してから再試行してください。", "Disconnect the camera before proceeding.");
                case "ADB_STORAGE_LOW": return L("Questの空き容量が不足しています。空き容量を増やしてから「再試行」を押してください。", "Free space on your Quest, then select Retry.");
                case "ADB_STORAGE":
                case "ADB_TARGET_CHANGED":
                    return L("Questの状態を確認できませんでした。USB接続と許可を確認し、「再試行」を押してください。", "Check the Quest USB connection and approval, then select Retry.");
                case "ADB_START": return L("接続ツールを起動できません。Windowsのセキュリティ通知とログを確認し、再試行してください。", "The connection tool could not start. Check Windows security notifications and the log, then retry.");
                case "ADB_SERVER": return L("接続サービスが応答していません。ほかのQuest接続作業の完了を待ってから再試行してください。", "The connection service did not respond. Finish any other Quest connection tasks, then retry.");
                case "ADB_DEVICES": return L("接続端末の一覧を取得できません。USB接続を確認して再試行してください。", "Could not list devices. Check the USB connection and retry.");
                case "ADB_PORT_CONFLICT": return L("別のアプリが接続用ポート5037を使用しています。そのアプリの作業を終えて再試行してください。", "Another application is using port 5037. Finish its work before retrying.");
                case "ADB_VERSION_CONFLICT": return L("互換性のない接続サービスが実行中です。そのサービスを使用中のアプリを終了してから再試行してください。", "An incompatible connection service is running. Close the application that is using it before retrying.");
                case "ADB_REPLACE_SCOPE": return L("所有者のアプリとして安全に入れ替えできませんでした。Questのアカウントとアプリの状態を確認してください。", "Check the Quest accounts and app ownership before trying replacement again.");
                case "ADB_DOWNGRADE": return L("Questには新しい版が入っています。現在のアプリを使用するか、新しいインストーラーを使用してください。", "Your Quest already has a newer version. Keep it or use a newer installer.");
                case "ADB_REMOVE": return L("以前のアプリの削除結果を確認できませんでした。Questを接続したまま「再試行」を押してください。", "Removal could not be confirmed. Keep the Quest connected and select Retry.");
                case "ADB_INSTALL_AFTER_REPLACE": return L("以前のアプリの入れ替え後にインストールが中断しました。Questを接続し、「再試行」で保存済みAPKを使ってください。", "Installation stopped after the old app was removed. Connect your Quest and select Retry to use the saved APK.");
                case "ADB_INSTALL":
                case "ADB_POST_VERIFY": return L("インストール結果を確認できませんでした。Questの接続を確認し、「再試行」を押してください。", "The install could not be confirmed. Check your Quest connection and select Retry.");
                case "ENGINE_COMPLETION_MISSING": return L("完了通知を確認できませんでした。Quest上のアプリの状態を確認してください。", "The completion notice was not received. Check the app on your Quest.");
                case "ADB_PACKAGES":
                case "ADB_APK_PATH":
                case "ADB_APK_CERTIFICATE": return L("以前のアプリを確認できませんでした。Questを接続し、アプリを閉じて「再試行」を押してください。", "The installed app could not be checked. Connect your Quest, close the app and select Retry.");
                case "RELEASE_TRUST_PENDING": return L("正式署名の確認待ちです。公開版Installerをお待ちください。", "The official signing certificate is pending. Wait for the published installer.");
                case "RELEASE_MISSING": return L("正式配布版はまだ利用できません。", "No official release is available yet.");
                case "GITHUB_LIMIT": return L("GitHubに接続できません。時間をおいて再試行してください。", "GitHub access is limited. Wait and retry.");
                case "DOWNLOAD_SOURCE":
                case "DOWNLOAD_FAILED": return L("公式配布先から取得できません。接続を確認して再試行してください。", "The official download failed. Check your connection and retry.");
                case "RELEASE_ASSET":
                case "RELEASE_METADATA":
                case "APK_SIZE":
                case "APK_PACKAGE":
                case "APK_VERSION":
                case "APK_SIGNATURE":
                case "APK_CERTIFICATE":
                case "APK_DOWNGRADE": return L("配布APKを確認できません。公開元を確認してから再試行してください。", "The release could not be verified. Check the official release before retrying.");
                case "ADB_SERVER_CONFLICT": return L("別のアプリがQuest接続を使用中です。そのアプリを閉じて再試行してください。", "Another application is using the Quest connection. Close it and retry.");
                case "NETWORK_INTERRUPTED": return L("通信が中断されました。接続を確認して再試行してください。", "The connection was interrupted. Check it and retry.");
                default: return L("PCの空き容量と接続を確認して再試行してください。再発する場合はサポートに連絡してください。", "Check PC storage and your connection, then retry. Contact support if it happens again.");
            }
        }

        private void UpdateControls()
        {
            foreach (var button in new[] { install, update, build, refresh }) button.Enabled = !busy;
            cancel.Enabled = busy && currentPhase != "install";
            retry.Enabled = !busy && lastAction != null;
            openApk.Enabled = !busy && apkPath != null && File.Exists(apkPath);
            japanese.Enabled = english.Enabled = !busy;
        }

        private static void SetLanguageButton(Button choice, bool selected)
        {
            choice.BackColor = selected ? Color.FromArgb(55, 81, 105) : Navy;
            choice.FlatAppearance.BorderColor = Color.FromArgb(69, 94, 118);
            choice.AccessibleDescription = selected ? "Selected / 選択中" : "";
        }

        private void AppendLog(string line)
        {
            if (log.TextLength > 54000) log.Text = log.Text.Substring(log.TextLength - 42000);
            log.AppendText(line + Environment.NewLine);
        }

        private bool Consent(string caption, string url, string body)
        {
            using (var dialog = Dialog(caption, 430, 198))
            {
                dialog.Controls.Add(new Label { Text = body, Left = 16, Top = 16, Width = 395, Height = 67 });
                var link = new LinkLabel { Text = L("公式サイトで確認する", "Open the official terms"), Left = 16, Top = 82, Width = 395, Height = 32 };
                link.LinkClicked += delegate { Process.Start(url); };
                dialog.Controls.Add(link);
                AddDialogButtons(dialog, L("はい", "Yes"), L("キャンセル", "Cancel"));
                dialog.ActiveControl = (Control)dialog.CancelButton;
                var previous = phaseValue.Text;
                phaseValue.Text = PhaseName("consent");
                try { return dialog.ShowDialog(this) == DialogResult.OK; }
                finally { phaseValue.Text = previous; }
            }
        }

        internal Form ReplacementDialog(string model)
        {
            var heading = L("Astro Camera VRの更新", "Update Astro Camera VR");
            var dialog = Dialog(heading, 578, 280);
            dialog.BackColor = Color.White;
            dialog.Controls.Add(DialogLabel(heading, 22, 20, 534, 42, 21f, Ink, true));
            dialog.Controls.Add(DialogLabel(model, 24, 67, 530, 27, 10f, Muted, true));
            dialog.Controls.Add(DialogLabel(L(
                "Questには以前のAstro Camera VRがインストールされています。\n最新版のAstro Camera VRに入れ替えます。",
                "An earlier version of Astro Camera VR is installed on your Quest.\nIt will be replaced with the latest version."), 24, 100, 530, 57, 12f, Ink, false));
            var warning = DialogLabel(L(
                "以前のアプリの設定やアプリ内に保存した画像などが\n削除される場合があります。",
                "Settings, images saved in the app, and other app data may be deleted."),
                24, 163, 530, 56, 12f, Color.FromArgb(107, 57, 15), true);
            warning.BackColor = Color.FromArgb(255, 242, 224);
            warning.Padding = new Padding(10, 5, 10, 0);
            dialog.Controls.Add(warning);
            var accept = DialogAction(L("インストールを続ける", "Continue installation"), DialogResult.OK, 248, 228, 177, Accent, Color.White);
            var dismiss = DialogAction(L("キャンセル", "Cancel"), DialogResult.Cancel, 432, 228, 122, Color.FromArgb(229, 240, 242), Ink);
            dialog.Controls.Add(accept);
            dialog.Controls.Add(dismiss);
            dialog.CancelButton = dismiss;
            dialog.ActiveControl = dismiss;
            return dialog;
        }

        internal Form CompletionDialog()
        {
            var heading = L("インストールが完了しました", "Installation complete");
            var dialog = Dialog(heading, 644, 432);
            dialog.BackColor = Color.White;
            dialog.Controls.Add(DialogLabel(heading, 24, 19, 594, 47, 23f, Ink, true));
            dialog.Controls.Add(DialogLabel("Astro Camera VR " + (string.IsNullOrEmpty(releaseVersion) ? "0.2.9.1" : ShortVersion(releaseVersion)), 26, 68, 470, 31, 14f, Accent, true));
            var done = DialogLabel("100%", 544, 68, 74, 31, 14f, Accent, true);
            done.TextAlign = ContentAlignment.MiddleRight;
            dialog.Controls.Add(done);
            var bar = new Panel { BackColor = Accent, Size = new Size(592, 10), Location = new Point(26, 104) };
            dialog.Controls.Add(bar);
            var steps = new[] {
                L("QuestとPCを接続しているUSBケーブルを取り外してください。",
                    "Disconnect the USB cable connecting your Quest to this PC."),
                L("QHYカメラをQuestのUSB端子に接続してください。",
                    "Connect your QHY camera to the USB port on your Quest."),
                L("QuestでAstro Camera VRを起動してください。",
                    "Launch Astro Camera VR on your Quest."),
                L("USBアクセスを許可し、アプリの「接続」ボタンを押してください。",
                    "Allow USB access if prompted, then select Connect in the app.")
            };
            for (var i = 0; i < steps.Length; i++)
            {
                var top = 135 + i * 59;
                var number = DialogLabel((i + 1).ToString(), 26, top + 3, 34, 34, 14f, Color.White, true);
                number.BackColor = Accent;
                number.TextAlign = ContentAlignment.MiddleCenter;
                dialog.Controls.Add(number);
                dialog.Controls.Add(DialogLabel(steps[i], 73, top, 546, 51, 14f, Ink, false));
            }
            var finish = DialogAction(L("終了", "Finish"), DialogResult.OK, 496, 377, 122, Accent, Color.White);
            dialog.Controls.Add(finish);
            dialog.AcceptButton = finish;
            return dialog;
        }

        private static Label DialogLabel(string text, int x, int y, int width, int height, float fontSize, Color color, bool bold)
        {
            return new Label { Text = text, Bounds = new Rectangle(x, y, width, height), ForeColor = color,
                Font = new Font("Yu Gothic UI", fontSize, bold ? FontStyle.Bold : FontStyle.Regular) };
        }

        private static Button DialogAction(string caption, DialogResult result, int x, int y, int width, Color background, Color foreground)
        {
            var button = Button(background, foreground);
            button.Dock = DockStyle.None;
            button.Bounds = new Rectangle(x, y, width, 39);
            button.Text = caption;
            button.DialogResult = result;
            return button;
        }

        private string ChooseQuest(IEnumerable choices)
        {
            using (var dialog = Dialog(L("Quest を選択", "Choose a Quest"), 370, 156))
            {
                var list = new ComboBox { DropDownStyle = ComboBoxStyle.DropDownList, Left = 16, Top = 19, Width = 336 };
                if (choices != null)
                    foreach (var model in choices) list.Items.Add((list.Items.Count + 1) + "  " + model);
                if (list.Items.Count > 0) list.SelectedIndex = 0;
                dialog.Controls.Add(list);
                AddDialogButtons(dialog, L("続ける", "Continue"), L("キャンセル", "Cancel"));
                return dialog.ShowDialog(this) == DialogResult.OK ? (list.SelectedIndex + 1).ToString() : "0";
            }
        }

        private Form Dialog(string title, int width, int height)
        {
            return new Form { Font = Font, Text = title, ClientSize = new Size(width, height), StartPosition = FormStartPosition.CenterParent,
                              FormBorderStyle = FormBorderStyle.FixedDialog, MaximizeBox = false, MinimizeBox = false, ShowInTaskbar = false };
        }

        private static void AddDialogButtons(Form dialog, string ok, string cancel)
        {
            var accept = new Button { Text = ok, DialogResult = DialogResult.OK, Size = new Size(100, 32),
                                      Location = new Point(dialog.ClientSize.Width - 226, dialog.ClientSize.Height - 48) };
            var dismiss = new Button { Text = cancel, DialogResult = DialogResult.Cancel, Size = new Size(100, 32),
                                       Location = new Point(dialog.ClientSize.Width - 112, dialog.ClientSize.Height - 48) };
            dialog.Controls.Add(accept);
            dialog.Controls.Add(dismiss);
            dialog.AcceptButton = accept;
            dialog.CancelButton = dismiss;
        }

        private void OpenFolder(string folder)
        {
            Directory.CreateDirectory(folder);
            Process.Start("explorer.exe", Engine.Quote(folder));
        }

        private string L(string japanese, string english) { return ja ? japanese : english; }

        private static TableLayoutPanel Grid(int cols, int rows)
        {
            return new TableLayoutPanel { ColumnCount = cols, RowCount = rows, Dock = DockStyle.Fill,
                                          Margin = Padding.Empty, GrowStyle = TableLayoutPanelGrowStyle.FixedSize };
        }

        private static void Heights(TableLayoutPanel grid, params float[] sizes)
        {
            foreach (var size in sizes)
                grid.RowStyles.Add(size < 0 ? new RowStyle(SizeType.Percent, 100) : new RowStyle(SizeType.Absolute, size));
        }

        private static Label Label(string text, float size, Color color, bool bold)
        {
            return new Label { Text = text, Dock = DockStyle.Fill, ForeColor = color,
                Font = new Font("Yu Gothic UI", size, bold ? FontStyle.Bold : FontStyle.Regular), Margin = Padding.Empty,
                TextAlign = ContentAlignment.MiddleLeft, AutoEllipsis = true };
        }

        private static Button Button(Color background, Color foreground)
        {
            var button = new Button { Dock = DockStyle.Fill, BackColor = background, ForeColor = foreground, FlatStyle = FlatStyle.Flat,
                                      UseVisualStyleBackColor = false, Margin = new Padding(0, 4, 0, 3), Cursor = Cursors.Hand };
            button.FlatAppearance.BorderSize = 1;
            button.FlatAppearance.BorderColor = background == Color.White ? Color.FromArgb(183, 199, 209) : background;
            return button;
        }
    }
}
