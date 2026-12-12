using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Sockets;
using System.Reflection;
using System.Threading.Tasks;
using System.Windows.Forms;

namespace AstroInstaller
{
    internal static class CompletionRegression
    {
        private static string exe, fixture, root;

        [STAThread]
        public static int Main(string[] args)
        {
            try
            {
                exe = args[0];
                fixture = args[1];
                root = args[2];
                Directory.CreateDirectory(root);
                if (args.Length == 4 && args[3] == "legacy")
                {
                    CheckLegacy();
                    return 0;
                }
                foreach (var testCase in new[] { "success", "missing", "wrong-command", "nonzero", "cancelled" })
                    CheckEngine(testCase);
                Application.EnableVisualStyles();
                Application.SetCompatibleTextRenderingDefault(false);
                foreach (var language in new[] { "ja", "en" })
                {
                    CheckForm(language);
                    CheckAuthorizationCancellation(language);
                    CheckDownloadForm(language);
                }
                return 0;
            }
            catch (Exception ex) { Console.Error.WriteLine(ex); return 1; }
        }

        private static void CheckLegacy()
        {
            using (var test = new TestRun("legacy"))
            {
                var terminalSeen = new System.Threading.ManualResetEventSlim();
                var result = test.Engine.Run("install", "ja", test.Options("success"), new string[0],
                    e => { if (Engine.Value(e, "type") == "complete") terminalSeen.Set(); });
                if (!terminalSeen.Wait(12000) || !test.IsListening)
                    throw new InvalidOperationException("Legacy did not emit completion with its private ADB server active.");
                if (result.Wait(1600)) throw new InvalidOperationException("The previous bridge unexpectedly returned.");
                Console.WriteLine("PASS 1.0.6.3 remains waiting after complete while the private ADB is alive");
                test.StopServer();
                if (!result.Wait(6000) || result.Result != 0) throw new InvalidOperationException("Closing only the fixture ADB did not release the legacy wait.");
                Console.WriteLine("PASS releasing the isolated ADB pipe makes the previous bridge return immediately");
            }
        }

        private static void CheckEngine(string mode)
        {
            using (var test = new TestRun(mode))
            {
                string error = null;
                var result = test.Engine.Run("install", "ja", test.Options(mode), new string[0],
                    e => { if (Engine.Value(e, "type") == "error") error = Engine.Value(e, "code"); });
                var expected = mode == "success" ? 0 : mode == "nonzero" ? 7 : mode == "cancelled" ? 3 : 1;
                if (!result.Wait(12000) || result.Result != expected || !test.IsListening)
                    throw new InvalidOperationException("Unexpected bridge outcome: " + mode);
                if ((mode == "missing" || mode == "wrong-command") && error != "ENGINE_COMPLETION_MISSING")
                    throw new InvalidOperationException("Missing error for " + mode);
                Console.WriteLine("PASS fixed bridge {0}, exit {1}, private ADB alive", mode, result.Result);
            }
        }

        private static void CheckForm(string language)
        {
            using (var test = new TestRun("form-" + language))
            using (var form = new InstallerForm(test.Engine, language))
            using (var poll = new Timer { Interval = 25 })
            {
                var field = typeof(InstallerForm).GetField("progress", BindingFlags.NonPublic | BindingFlags.Instance);
                var progress = (ProgressBar)field.GetValue(form);
                var start = typeof(InstallerForm).GetMethod("Start", BindingFlags.NonPublic | BindingFlags.Instance);
                var countdown = Stopwatch.StartNew();
                bool saw95 = false, sawAuthorization = false, sawDialog = false, finished = false;
                var phase = (Label)typeof(InstallerForm).GetField("phaseValue", BindingFlags.NonPublic | BindingFlags.Instance).GetValue(form);
                Exception problem = null;
                form.FormClosed += (sender, args) => { finished = true; };
                form.Shown += (sender, args) => form.BeginInvoke(new Action(async () =>
                {
                    try { await (Task)start.Invoke(form, new object[] { "update-all" }); }
                    catch (Exception ex) { problem = ex; form.Close(); }
                }));
                poll.Tick += (sender, args) =>
                {
                    if (progress.Value == 95) saw95 = true;
                    if (progress.Value == 92 && phase.Text.Contains(language == "ja" ? "USBデバッグ" : "USB debugging")) sawAuthorization = true;
                    var dialogTitle = language == "ja" ? "インストールが完了しました" : "Installation complete";
                    var dialog = Application.OpenForms.Cast<Form>().FirstOrDefault(f => f.Text == dialogTitle);
                    if (dialog != null)
                    {
                        var texts = dialog.Controls.OfType<Label>().Select(t => t.Text).ToArray();
                        bool usb = texts.Any(t => language == "ja" ? t.Contains("USBケーブルを取り外し") : t.Contains("Disconnect the USB cable"));
                        bool camera = texts.Any(t => language == "ja" ? t.Contains("QHYカメラをQuest") : t.Contains("Connect your QHY camera"));
                        if (!sawAuthorization || !saw95 || progress.Value != 100 || !usb || !camera || !test.IsListening)
                            problem = new InvalidOperationException("Completion form content or progress did not match: " + language);
                        sawDialog = true;
                        using (var bitmap = new Bitmap(dialog.Width, dialog.Height))
                        {
                            dialog.DrawToBitmap(bitmap, new Rectangle(Point.Empty, bitmap.Size));
                            bitmap.Save(Path.Combine(root, "Completion-verified-" + language + ".png"));
                        }
                        var finish = dialog.Controls.OfType<Button>().Single(b => b.Text == (language == "ja" ? "終了" : "Finish"));
                        finish.PerformClick();
                    }
                    if (countdown.Elapsed.TotalSeconds > 16)
                    {
                        problem = new InvalidOperationException("Form did not finish: " + language);
                        test.StopServer();
                        form.Close();
                        Application.ExitThread();
                    }
                };
                poll.Start();
                Application.Run(form);
                poll.Stop();
                if (problem != null) throw problem;
                if (!finished || !sawDialog) throw new InvalidOperationException("Finish did not close the form.");
                Console.WriteLine("PASS UI {0}: 95 to 100; USB and QHY directions; Finish; private ADB remained alive", language);
            }
        }

        private static void CheckAuthorizationCancellation(string language)
        {
            using (var test = new TestRun("form-cancel-" + language))
            using (var form = new InstallerForm(test.Engine, language))
            using (var poll = new Timer { Interval = 25 })
            {
                var start = typeof(InstallerForm).GetMethod("Start", BindingFlags.NonPublic | BindingFlags.Instance);
                var phase = (Label)typeof(InstallerForm).GetField("phaseValue", BindingFlags.NonPublic | BindingFlags.Instance).GetValue(form);
                var cancel = (Button)typeof(InstallerForm).GetField("cancel", BindingFlags.NonPublic | BindingFlags.Instance).GetValue(form);
                var clock = Stopwatch.StartNew();
                Exception problem = null;
                bool clicked = false;
                form.Shown += (sender, args) => form.BeginInvoke(new Action(async () =>
                {
                    try
                    {
                        await (Task)start.Invoke(form, new object[] { "update-all" });
                        if (!clicked || !test.Engine.Cancelled || test.IsListening)
                            problem = new InvalidOperationException("USB authorization cancellation attempted to proceed: " + language);
                    }
                    catch (Exception ex) { problem = ex; }
                    finally { form.Close(); }
                }));
                poll.Tick += (sender, args) =>
                {
                    if (!clicked && cancel.Enabled && phase.Text.Contains(language == "ja" ? "USBデバッグ" : "USB debugging"))
                    {
                        clicked = true;
                        cancel.PerformClick();
                    }
                    if (clock.Elapsed.TotalSeconds > 8)
                    {
                        problem = new InvalidOperationException("USB authorization cancellation timed out: " + language);
                        test.Engine.Cancel();
                        form.Close();
                        Application.ExitThread();
                    }
                };
                poll.Start();
                Application.Run(form);
                if (problem != null) throw problem;
                Console.WriteLine("PASS UI {0}: cancel during USB authorization before device write", language);
            }
        }

        private static void CheckDownloadForm(string language)
        {
            using (var test = new TestRun("form-download-" + language))
            using (var form = new InstallerForm(test.Engine, language))
            {
                Exception problem = null;
                var start = typeof(InstallerForm).GetMethod("Start", BindingFlags.NonPublic | BindingFlags.Instance);
                form.Shown += (sender, args) => form.BeginInvoke(new Action(async () =>
                {
                    try
                    {
                        await (Task)start.Invoke(form, new object[] { "download-only" });
                        var progress = (ProgressBar)typeof(InstallerForm)
                            .GetField("progress", BindingFlags.NonPublic | BindingFlags.Instance).GetValue(form);
                        var phase = (Label)typeof(InstallerForm)
                            .GetField("phaseValue", BindingFlags.NonPublic | BindingFlags.Instance).GetValue(form);
                        if (progress.Value != 100 || test.IsListening
                            || !phase.Text.Contains(language == "ja" ? "ダウンロードと検証" : "downloaded and verified"))
                            throw new InvalidOperationException("Download-only did not complete independently: " + language);
                        using (var bitmap = new Bitmap(form.Width, form.Height))
                        {
                            form.DrawToBitmap(bitmap, new Rectangle(Point.Empty, bitmap.Size));
                            bitmap.Save(Path.Combine(root, "Download-verified-" + language + ".png"));
                        }
                    }
                    catch (Exception ex) { problem = ex; }
                    finally { form.Close(); }
                }));
                Application.Run(form);
                if (problem != null) throw problem;
                Console.WriteLine("PASS UI {0}: verified download reached 100%, no ADB process or install dialog", language);
            }
        }

        private sealed class TestRun : IDisposable
        {
            private readonly int port;
            private readonly string directory;
            internal readonly Engine Engine;
            internal TestRun(string name)
            {
                var listener = new TcpListener(IPAddress.Loopback, 0);
                listener.Start();
                port = ((IPEndPoint)listener.LocalEndpoint).Port;
                listener.Stop();
                directory = Path.Combine(root, name);
                var repo = Path.Combine(directory, "fixture");
                Directory.CreateDirectory(Path.Combine(repo, "scripts"));
                var entry = Path.Combine(repo, "scripts", "installer.ps1");
                if (name.StartsWith("form-", StringComparison.Ordinal))
                {
                    // The real form supplies no fixture options; pin them in a private script copy.
                    string source = File.ReadAllText(fixture)
                        .Replace("[string]$Adb, [int]$Port", "[string]$Adb = '" + exe.Replace("'", "''") + "', [int]$Port = " + port);
                    File.WriteAllText(entry, source, new System.Text.UTF8Encoding(true));
                }
                else File.Copy(fixture, entry);
                Engine = new Engine(entry, directory);
            }

            internal string[] Options(string mode)
            {
                return new[] { "-Adb", exe, "-Port", port.ToString(), "-Mode", mode };
            }

            internal bool IsListening
            {
                get
                {
                    if (!File.Exists(Path.Combine(directory, "adb-fixture-started.txt"))) return false;
                    try { using (var probe = new TcpClient()) probe.Connect(IPAddress.Loopback, port); return true; }
                    catch (SocketException) { return false; }
                }
            }

            internal void StopServer()
            {
                if (!IsListening) return;
                var info = new ProcessStartInfo(exe, "-P " + port + " kill-server")
                { UseShellExecute = false, CreateNoWindow = true };
                info.EnvironmentVariables.Remove("ADB_SERVER_SOCKET");
                using (var child = Process.Start(info)) child.WaitForExit(3000);
            }

            public void Dispose() { StopServer(); }
        }
    }
}
