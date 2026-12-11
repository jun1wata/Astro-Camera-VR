using System;
using System.IO;
using System.Net;

namespace AstroRelease
{
    public static class HttpsDownload
    {
        public static void Get(string address, string path, long maximumBytes, string source)
        {
            if (maximumBytes < 1 || maximumBytes > 64 * 1024 * 1024) throw new ArgumentOutOfRangeException("maximumBytes");
            Uri url = new Uri(address);
            DateTime deadline = DateTime.UtcNow.AddMinutes(5);
            for (int hop = 0; hop < 6; hop++)
            {
                if (!Allowed(url, source)) throw new InvalidDataException("[DOWNLOAD_SOURCE] Unauthorized download host.");
                var request = (HttpWebRequest)WebRequest.Create(url);
                request.AllowAutoRedirect = false;
                request.Timeout = 20000;
                request.ReadWriteTimeout = 20000;
                request.UserAgent = "Astro-Camera-VR-Installer/1.0.7";
                request.Accept = source == "api" ? "application/vnd.github+json" : "application/octet-stream";
                if (source == "api") request.Headers["X-GitHub-Api-Version"] = "2022-11-28";
                using (var response = Receive(request, source))
                {
                    int status = (int)response.StatusCode;
                    if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308)
                    {
                        string location = response.Headers[HttpResponseHeader.Location];
                        if (location == null || !Uri.TryCreate(url, location, out url))
                            throw new InvalidDataException("[DOWNLOAD_SOURCE] Invalid redirect.");
                        continue;
                    }
                    if (status != 200 || response.ContentLength > maximumBytes)
                        throw new InvalidDataException("[DOWNLOAD_FAILED] Unexpected HTTP response or size.");
                    using (var output = new FileStream(path, FileMode.CreateNew, FileAccess.Write, FileShare.None))
                    using (var input = response.GetResponseStream())
                    {
                        var buffer = new byte[65536];
                        int count;
                        while ((count = input.Read(buffer, 0, buffer.Length)) != 0)
                        {
                            if (DateTime.UtcNow > deadline || count > maximumBytes - output.Length)
                                throw new IOException("[DOWNLOAD_FAILED] Transfer exceeded its deadline or size.");
                            output.Write(buffer, 0, count);
                        }
                        if (output.Length == 0 || (response.ContentLength >= 0 && response.ContentLength != output.Length))
                            throw new IOException("[NETWORK_INTERRUPTED] Incomplete response.");
                    }
                    return;
                }
            }
            throw new InvalidDataException("[DOWNLOAD_SOURCE] Too many redirects.");
        }

        private static HttpWebResponse Receive(HttpWebRequest request, string source)
        {
            try { return (HttpWebResponse)request.GetResponse(); }
            catch (WebException error)
            {
                var response = error.Response as HttpWebResponse;
                if (response == null) throw new IOException("[NETWORK_INTERRUPTED] Could not connect to the download service.");
                using (response)
                {
                    int code = (int)response.StatusCode;
                    if (source == "api" && code == 404) throw new IOException("[RELEASE_MISSING] No public stable release was found.");
                    if (source == "api" && (code == 403 || code == 429)) throw new IOException("[GITHUB_LIMIT] GitHub access is restricted or rate limited.");
                    throw new IOException("[DOWNLOAD_FAILED] Download service returned HTTP " + code + ".");
                }
            }
        }

        internal static bool Allowed(Uri uri, string source)
        {
            if (!uri.IsAbsoluteUri || uri.Scheme != "https" || uri.Port != 443 || uri.UserInfo.Length != 0 || uri.Fragment.Length != 0)
                return false;
            switch (source)
            {
                case "api":
                    return uri.Host == "api.github.com" && uri.Query.Length == 0
                        && uri.AbsolutePath == "/repos/jun1wata/Astro-Camera-VR/releases/latest";
                case "adb":
                    return uri.Host == "dl.google.com" && uri.Query.Length == 0
                        && uri.AbsolutePath == "/android/repository/platform-tools_r36.0.0-win.zip";
                case "asset":
                    if (uri.Host == "github.com")
                        return uri.Query.Length == 0 && uri.AbsolutePath.StartsWith("/jun1wata/Astro-Camera-VR/releases/download/", StringComparison.Ordinal);
                    return uri.Host == "release-assets.githubusercontent.com" || uri.Host == "objects.githubusercontent.com";
                default:
                    return false;
            }
        }
    }
}