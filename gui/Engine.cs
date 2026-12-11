using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading.Tasks;
using System.Web.Script.Serialization;

namespace AstroInstaller
{
    internal sealed class Engine
    {
        private readonly string script;
        private readonly object gate = new object();
        private Process running;
        private IntPtr job;
        private bool installing;
        internal readonly string Workspace;
        internal bool Cancelled { get; private set; }

        internal Engine(string script, string workspace)
        {
            this.script = script;
            Workspace = workspace;

        }

        internal Task<int> Run(string command, string language, string[] additional, string[] input,
                               Action<IDictionary<string, object>> deliver)
        {
            return Task.Run(() => Execute(command, language, additional, input, deliver));
        }

        private int Execute(string command, string language, string[] additional, string[] input,
                            Action<IDictionary<string, object>> deliver)
        {
            var args = new[] { "-NoLogo", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                "-File", script, command, "-WorkDirectory", Workspace, "-Language", language, "-GuiMode" };
            using (var process = new Process())
            {
                process.StartInfo = new ProcessStartInfo
                {
                    FileName = Path.Combine(Environment.SystemDirectory, @"WindowsPowerShell\v1.0\powershell.exe"),
                    Arguments = string.Join(" ", args.Concat(additional).Select(Quote)),
                    UseShellExecute = false, CreateNoWindow = true, RedirectStandardOutput = true,
                    RedirectStandardError = true, RedirectStandardInput = true,
                    StandardOutputEncoding = new UTF8Encoding(false), StandardErrorEncoding = new UTF8Encoding(false),
                    WorkingDirectory = Path.GetDirectoryName(Path.GetDirectoryName(script))
                };
                var serializer = new JavaScriptSerializer();
                var terminal = new TaskCompletionSource<bool>();
                process.OutputDataReceived += delegate(object sender, DataReceivedEventArgs e)
                {
                    if (e.Data == null)
                    {
                        terminal.TrySetResult(false);
                        return;
                    }
                    if (!e.Data.StartsWith("@@ASTRO@@", StringComparison.Ordinal)) return;
                    IDictionary<string, object> message;
                    try { message = serializer.Deserialize<Dictionary<string, object>>(e.Data.Substring(9)); }
                    catch (ArgumentException) { return; }
                    if (message == null) return;
                    var type = Value(message, "type");
                    if (type == "phase" && Value(message, "phase") == "install")
                    {
                        lock (gate)
                        {
                            if (running == process && !Cancelled && !process.HasExited)
                            {
                                installing = true;
                                try { SendLine(process, "INSTALL_READY"); }
                                catch (IOException) { TerminateJobObject(job, 1); }
                            }
                        }
                    }
                    if (type == "complete")
                    {
                        var outcome = Value(message, "outcome");
                        bool valid = command == "check" || command == "quest-status" ? outcome == "checked"
                            : command == "download-only" ? outcome == "downloaded"
                            : outcome == "installed" || (command == "update-all" && outcome == "current");
                        if (valid && Value(message, "command") == command && Value(message, "percent") == "100")
                        {
                            deliver(message);
                            terminal.TrySetResult(true);
                        }
                        return;
                    }
                    deliver(message);
                    if (type == "error" || type == "cancelled")
                        terminal.TrySetResult(false);
                };
                process.ErrorDataReceived += delegate { }; // Engine emits sanitized errors on its protocol.
                lock (gate)
                {
                    if (running != null) throw new InvalidOperationException("The installer is already running.");
                    Cancelled = false;
                    installing = false;
                    job = CreateJobObject(IntPtr.Zero, null);
                    if (job == IntPtr.Zero) throw new System.ComponentModel.Win32Exception();
                    try
                    {
                        process.Start();
                        if (!AssignProcessToJobObject(job, process.Handle))
                        {
                            process.Kill();
                            throw new InvalidOperationException("Windows could not isolate the installer process.");
                        }
                        running = process;
                    }
                    catch
                    {
                        CloseHandle(job);
                        job = IntPtr.Zero;
                        throw;
                    }
                }
                try
                {
                    process.BeginOutputReadLine();
                    process.BeginErrorReadLine();
                    lock (gate)
                    {
                        if (!Cancelled)
                        {
                            SendLine(process, "READY");
                            foreach (var answer in input) SendLine(process, answer);
                        }
                    }
                    // The parameterless wait also waits for stdout/stderr EOF. A live descendant
                    // can hold a write handle after the PowerShell engine itself has exited.
                    while (!process.WaitForExit(250)) { }
                    var exit = process.ExitCode;
                    var receivedCompletion = terminal.Task.Wait(3000) && terminal.Task.Result;
                    process.CancelOutputRead();
                    process.CancelErrorRead();
                    if (exit == 0 && !receivedCompletion)
                    {
                        deliver(new Dictionary<string, object>
                        {
                            { "type", "error" }, { "code", "ENGINE_COMPLETION_MISSING" }
                        });
                        return 1;
                    }
                    return exit;
                }
                finally
                {
                    lock (gate)
                    {
                        if (!process.HasExited) TerminateJobObject(job, 1);
                        running = null;
                        CloseHandle(job);
                        job = IntPtr.Zero;
                    }
                }
            }
        }

        internal void Answer(string response)
        {
            lock (gate)
            {
                if (running == null || running.HasExited || Cancelled) return;
                try { SendLine(running, response); }
                catch (IOException) { }
            }
        }

        private static void SendLine(Process process, string text)
        {
            var bytes = Encoding.UTF8.GetBytes(text + "\n");
            try
            {
                var stream = process.StandardInput.BaseStream;
                stream.Write(bytes, 0, bytes.Length);
                stream.Flush();
            }
            finally { Array.Clear(bytes, 0, bytes.Length); }
        }

        internal void Cancel()
        {
            lock (gate)
            {
                if (installing || running == null || running.HasExited) return;
                Cancelled = TerminateJobObject(job, 1);
            }
        }

        internal static string Value(IDictionary<string, object> message, string key)
        {
            object found;
            return message.TryGetValue(key, out found) && found != null ? Convert.ToString(found) : "";
        }

        internal static string Quote(string value)
        {
            var result = new StringBuilder("\"");
            int slashes = 0;
            foreach (var character in value)
            {
                if (character == '\\') { slashes++; continue; }
                if (character == '"') result.Append('\\', 2 * slashes + 1);
                else result.Append('\\', slashes);
                result.Append(character);
                slashes = 0;
            }
            result.Append('\\', slashes * 2).Append('"');
            return result.ToString();
        }

        [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
        private static extern IntPtr CreateJobObject(IntPtr attributes, string name);
        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool AssignProcessToJobObject(IntPtr job, IntPtr process);
        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool TerminateJobObject(IntPtr job, uint code);
        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool CloseHandle(IntPtr handle);
    }
}
