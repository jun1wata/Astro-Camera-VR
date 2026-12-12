using System;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Threading.Tasks;

public sealed class AdbSocketFixture : IDisposable
{
    private readonly TcpListener listener;
    private readonly Task worker;
    private volatile bool stopping;
    public int Port { get; private set; }

    public AdbSocketFixture(string reply)
    {
        listener = new TcpListener(IPAddress.Loopback, 0);
        listener.Start();
        Port = ((IPEndPoint)listener.LocalEndpoint).Port;
        worker = Task.Run(async () =>
        {
            try
            {
                while (true)
                {
                    using (var client = await listener.AcceptTcpClientAsync())
                    {
                        var stream = client.GetStream();
                        var request = new byte[16];
                        await stream.ReadAsync(request, 0, request.Length);
                        var bytes = Encoding.ASCII.GetBytes(reply);
                        if (bytes.Length == 0) { await Task.Delay(800); continue; }
                        foreach (var value in bytes)
                        {
                            stream.WriteByte(value);
                            await Task.Delay(5);
                        }
                    }
                }
            }
            catch (ObjectDisposedException) { }
            catch (SocketException) { }
            catch (InvalidOperationException) { if (!stopping) throw; }
            catch (System.IO.IOException) { }
        });
    }

    public void Dispose()
    {
        stopping = true;
        listener.Stop();
        worker.Wait(2000);
    }
}
