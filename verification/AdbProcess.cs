using System;
using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading.Tasks;
using Microsoft.Win32.SafeHandles;

namespace AstroRelease
{
    public sealed class AdbServerProcess : IDisposable
    {
        private readonly SafeWaitHandle handle;

        private AdbServerProcess(IntPtr process)
        {
            handle = new SafeWaitHandle(process, true);
        }

        public static AdbServerProcess Start(string adbPath, int port, string oneDevice)
        {
            var start = new StartupInfo { Size = Marshal.SizeOf(typeof(StartupInfo)) };
            var arguments = new StringBuilder(AdbCommand.Quote(adbPath) + " -L tcp:localhost:" + port);
            if (!string.IsNullOrEmpty(oneDevice))
                arguments.Append(" --one-device ").Append(AdbCommand.Quote(oneDevice));
            arguments.Append(" server nodaemon");
            ProcessInformation process;
            // The server outlives the launcher. Do not pass the GUI bridge's pipe handles.
            if (!CreateProcess(adbPath, arguments, IntPtr.Zero, IntPtr.Zero, false,
                               0x08000000, IntPtr.Zero, Path.GetDirectoryName(adbPath), ref start, out process))
                throw new Win32Exception();
            CloseHandle(process.Thread);
            return new AdbServerProcess(process.Process);
        }

        public int? ExitCode
        {
            get
            {
                uint result = WaitForSingleObject(handle, 0);
                if (result == 258) return null;
                int code;
                if (result != 0 || !GetExitCodeProcess(handle, out code)) throw new Win32Exception();
                return code;
            }
        }

        public void Dispose() { handle.Dispose(); }

        [StructLayout(LayoutKind.Sequential)]
        private struct StartupInfo
        {
            public int Size;
            public IntPtr Reserved, Desktop, Title;
            public int X, Y, XSize, YSize, XChars, YChars, Fill, Flags;
            public short Show, ReservedCount;
            public IntPtr ReservedData, Input, Output, Error;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct ProcessInformation
        {
            public IntPtr Process, Thread;
            public int ProcessId, ThreadId;
        }

        [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
        private static extern bool CreateProcess(string applicationName, StringBuilder commandLine,
            IntPtr processAttributes, IntPtr threadAttributes, bool inheritHandles, uint flags,
            IntPtr environment, string currentDirectory, ref StartupInfo startup, out ProcessInformation process);
        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern uint WaitForSingleObject(SafeWaitHandle handle, uint milliseconds);
        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool GetExitCodeProcess(SafeWaitHandle handle, out int exitCode);
        [DllImport("kernel32.dll")]
        private static extern bool CloseHandle(IntPtr handle);
    }

    public sealed class AdbCommand
    {
        public int? ExitCode { get; private set; }
        public string[] Output { get; private set; }

        public static AdbCommand Run(string path, string[] arguments, int timeoutMs)
        {
            using (var process = new Process())
            {
                process.StartInfo = new ProcessStartInfo
                {
                    FileName = path,
                    Arguments = string.Join(" ", arguments.Select(Quote)),
                    WorkingDirectory = Path.GetDirectoryName(path),
                    UseShellExecute = false,
                    CreateNoWindow = true,
                    RedirectStandardInput = true,
                    RedirectStandardOutput = true,
                    RedirectStandardError = true
                };
                process.Start();
                process.StandardInput.Close();
                var output = process.StandardOutput.ReadToEndAsync();
                var error = process.StandardError.ReadToEndAsync();
                if (!process.WaitForExit(timeoutMs))
                {
                    // This handle refers only to our short-lived client, never the shared server.
                    try { process.Kill(); }
                    catch (InvalidOperationException) { }
                    return new AdbCommand { Output = new string[0] };
                }
                if (!Task.WaitAll(new Task[] { output, error }, 1000))
                    return new AdbCommand { Output = new string[0] };
                return new AdbCommand
                {
                    ExitCode = process.ExitCode,
                    Output = output.Result.Split(new[] { "\r\n", "\n" }, StringSplitOptions.RemoveEmptyEntries)
                };
            }
        }

        internal static string Quote(string value)
        {
            var text = new StringBuilder("\"");
            int slashes = 0;
            foreach (char character in value)
            {
                if (character == '\\') { slashes++; continue; }
                if (character == '"') text.Append('\\', slashes + 1);
                text.Append('\\', slashes).Append(character);
                slashes = 0;
            }
            text.Append('\\', slashes * 2).Append('"');
            return text.ToString();
        }
    }
}
