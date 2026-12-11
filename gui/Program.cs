using System;
using System.Drawing;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Security.Cryptography;
using System.Text;
using System.Threading.Tasks;
using System.Windows.Forms;

namespace AstroInstaller
{
    internal static class Program
    {
        [STAThread]
        public static int Main(string[] args)
        {
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            var selfTest = Arg(args, "--self-test");
            var capture = Arg(args, "--capture");
            try
            {
                var local = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
                var store = Path.GetFullPath(Arg(args, "--engine-cache") ?? Path.Combine(local, "AstroCameraVR-Lite", "engine"));
                var work = Path.GetFullPath(Arg(args, "--workspace") ?? Path.Combine(local, "AstroCameraVR-Lite", "work"));
                var engine = new Engine(ExtractEngine(store), work);
                if (selfTest != null) return TestBridge(engine, selfTest).GetAwaiter().GetResult();
                using (var form = new InstallerForm(engine, Arg(args, "--language")))
                {
                    if (capture != null)
                    {
                        Directory.CreateDirectory(capture);
                        form.Shown += delegate
                        {
                            form.BeginInvoke(new Action(delegate
                            {
                                foreach (var language in new[] { "ja", "en" })
                                {
                                    form.SetLanguage(language);
                                    form.PerformLayout();
                                    SaveForm(form, Path.Combine(capture, "Installer-" + language + ".png"));
                                    using (var replacement = form.ReplacementDialog("Quest 3"))
                                        CaptureDialog(form, replacement, Path.Combine(capture, "Replacement-" + language + ".png"));
                                    using (var completion = form.CompletionDialog())
                                        CaptureDialog(form, completion, Path.Combine(capture, "Completion-" + language + ".png"));
                                }
                                form.Close();
                            }));
                        };
                    }
                    Application.Run(form);
                }
                return 0;
            }
            catch (Exception error)
            {
                if (selfTest != null) File.AppendAllText(selfTest, error.ToString());
                else MessageBox.Show(error.Message, "Astro Camera VR Installer", MessageBoxButtons.OK, MessageBoxIcon.Error);
                return 1;
            }
        }

        private static void CaptureDialog(Form parent, Form dialog, string path)
        {
            dialog.Show(parent);
            dialog.PerformLayout();
            SaveForm(dialog, path);
            dialog.Close();
        }

        private static void SaveForm(Form form, string path)
        {
            using (var bitmap = new Bitmap(form.Width, form.Height))
            {
                form.DrawToBitmap(bitmap, new Rectangle(Point.Empty, bitmap.Size));
                bitmap.Save(path);
            }
        }

        private static async Task<int> TestBridge(Engine engine, string output)
        {
            var lines = new StringBuilder();
            foreach (var command in new[] { "check", "quest-status" })
            {
                bool completed = false, status = false;
                var code = await engine.Run(command, "en", new string[0], new string[0], message =>
                {
                    var type = Engine.Value(message, "type");
                    if (type == "complete") completed = true;
                    if (type == "quest") status = true;
                    lines.AppendLine(command + ": " + type + " " + Engine.Value(message, "state"));
                });
                if (code != 0 || !completed || (command == "quest-status" && !status))
                    throw new InvalidOperationException("GUI bridge did not complete " + command);
            }
            File.WriteAllText(output, lines + "PASS embedded engine and GUI bridge" + Environment.NewLine);
            return 0;
        }

        private static string Arg(string[] args, string key)
        {
            var i = Array.IndexOf(args, key);
            if (i < 0) return null;
            if (i + 1 >= args.Length) throw new ArgumentException("Missing argument for " + key);
            return args[i + 1];
        }

        internal static string ExtractEngine(string store)
        {
            var assembly = typeof(Program).Assembly;
            byte[] payload;
            using (var resource = assembly.GetManifestResourceStream("AstroEngine.zip"))
            using (var memory = new MemoryStream())
            {
                if (resource == null) throw new InvalidOperationException("Installer engine resource is missing.");
                resource.CopyTo(memory);
                payload = memory.ToArray();
            }
            string hash;
            using (var sha = SHA256.Create()) hash = BitConverter.ToString(sha.ComputeHash(payload)).Replace("-", "").ToLowerInvariant();
            Directory.CreateDirectory(store);
            RejectLinks(store);
            var target = Path.Combine(store, hash);
            var temp = Path.Combine(store, Guid.NewGuid().ToString("N"));
            var writing = !Directory.Exists(target);
            var folder = writing ? temp : target;
            try
            {
                if (writing) Directory.CreateDirectory(temp);
                RejectLinks(folder);
                using (var zip = new ZipArchive(new MemoryStream(payload), ZipArchiveMode.Read))
                {
                    var seen = new System.Collections.Generic.HashSet<string>(StringComparer.OrdinalIgnoreCase);
                    foreach (var entry in zip.Entries)
                    {
                        var parts = entry.FullName.Split('/');
                        if (!seen.Add(entry.FullName) || parts.Any(p => p.Length == 0 || p == "." || p == ".." ||
                            p.IndexOfAny(Path.GetInvalidFileNameChars()) >= 0 || p.EndsWith(".") || p.EndsWith(" ")))
                            throw new InvalidDataException("Unsafe embedded source path.");
                        var dest = Path.Combine(folder, Path.Combine(parts));
                        if (writing)
                        {
                            Directory.CreateDirectory(Path.GetDirectoryName(dest));
                            entry.ExtractToFile(dest, false);
                        }
                        else
                        {
                            RejectLinks(dest);
                            using (var original = entry.Open())
                            using (var file = File.OpenRead(dest))
                            using (var sha = SHA256.Create())
                            {
                                if (!sha.ComputeHash(original).SequenceEqual(sha.ComputeHash(file)))
                                    throw new InvalidDataException("The cached installer engine has changed. Use a clean engine cache.");
                            }
                        }
                    }
                }
                if (writing)
                {
                    try { Directory.Move(temp, target); }
                    catch (IOException)
                    {
                        if (!Directory.Exists(target)) throw;
                        return ExtractEngine(store);
                    }
                }
                return Path.Combine(target, "scripts", "installer.ps1");
            }
            finally
            {
                if (writing && Directory.Exists(temp)) Directory.Delete(temp, true);
            }
        }

        private static void RejectLinks(string path)
        {
            for (var item = path; !string.IsNullOrEmpty(item); item = Path.GetDirectoryName(item))
            {
                if ((File.Exists(item) || Directory.Exists(item)) &&
                    (File.GetAttributes(item) & FileAttributes.ReparsePoint) != 0)
                    throw new InvalidDataException("Installer engine cache must use a local directory without links.");
            }
        }
    }
}
