function Confirm-LocalAdbServerVersion {
    # Query a running loopback server before launching an ADB client that might restart it.
    $client = [Net.Sockets.TcpClient]::new()
    try {
        $connect = $client.ConnectAsync([Net.IPAddress]::Loopback, 5037)
        try {
            if (!$connect.Wait(1500)) { Stop-Installer ADB_SERVER 'The local ADB server was not responsive.' }
        } catch {
            $cause = $_.Exception.GetBaseException()
            if ($cause -is [Net.Sockets.SocketException] -and $cause.SocketErrorCode -eq [Net.Sockets.SocketError]::ConnectionRefused) { return }
            throw
        }
        $stream = $client.GetStream()
        $stream.ReadTimeout = 1500
        $stream.WriteTimeout = 1500
        $request = [Text.Encoding]::ASCII.GetBytes('000chost:version')
        $stream.Write($request, 0, $request.Length)
        $reader = [IO.BinaryReader]::new($stream)
        $header = [Text.Encoding]::ASCII.GetString($reader.ReadBytes(12))
        if ($header -cne 'OKAY00040029') {
            Stop-Installer ADB_SERVER_CONFLICT 'An incompatible process is using the local ADB port. Close its owning application and retry.'
        }
    } catch {
        if ($_.Exception.Message -match '^\[ADB_') { throw }
        Stop-Installer ADB_SERVER_CONFLICT 'The process using the local ADB port could not be validated.'
    } finally { $client.Dispose() }
}