using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text;

namespace AstroRelease
{
    public sealed class Apk
    {
        public string Certificate { get; internal set; }
        public string Package { get; internal set; }
        public int VersionCode { get; internal set; }
        public string VersionName { get; internal set; }

        const uint RsaSha256 = 0x0103;
        const int ChunkSize = 1024 * 1024;
        const int MaxApkBytes = 64 * ChunkSize;

        internal static void Require(bool condition, string message)
        {
            if (!condition) throw new InvalidDataException(message);
        }

        internal static uint U32(byte[] data, int offset)
        {
            Require(offset >= 0 && offset <= data.Length - 4, "Truncated APK structure.");
            return BitConverter.ToUInt32(data, offset);
        }

        internal static int Size(byte[] data, int offset)
        {
            uint number = U32(data, offset);
            Require(number <= int.MaxValue, "APK structure exceeds the supported size.");
            return (int)number;
        }

        internal static int U16(byte[] data, int offset)
        {
            Require(offset >= 0 && offset <= data.Length - 2, "Truncated APK structure.");
            return BitConverter.ToUInt16(data, offset);
        }

        private static byte[] Slice(byte[] data, int offset, int count)
        {
            Require(offset >= 0 && count >= 0 && offset <= data.Length - count, "Invalid APK structure boundary.");
            var result = new byte[count];
            Buffer.BlockCopy(data, offset, result, 0, count);
            return result;
        }

        private sealed class Reader
        {
            readonly byte[] data;
            int offset;
            public Reader(byte[] data) { this.data = data; }
            public int Left { get { return data.Length - offset; } }
            public uint Number() { uint number = U32(data, offset); offset += 4; return number; }
            public byte[] Field()
            {
                uint length = Number();
                Require(length <= Left, "Invalid APK signer field length.");
                var field = Slice(data, offset, (int)length);
                offset += (int)length;
                return field;
            }
            public void End() { Require(Left == 0, "Unrecognized APK signer data."); }
        }

        public static Apk Verify(string path)
        {
            using (var input = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.Read))
            {
                Require(input.Length >= 54 && input.Length <= MaxApkBytes, "Unsupported APK size.");
                var bytes = new byte[(int)input.Length];
                using (var reader = new BinaryReader(input))
                    Require(reader.Read(bytes, 0, bytes.Length) == bytes.Length, "Incomplete APK read.");
                int eocd = EndOfDirectory(bytes);
                int directory = Size(bytes, eocd + 16);
                Require(directory >= 32 && directory <= eocd && Size(bytes, eocd + 12) == eocd - directory,
                    "Invalid APK central directory.");
                int block = SigningBlock(bytes, directory);
                byte[] v2, v3;
                SigningRecords(bytes, block, directory, out v2, out v3);
                var contentDigest = ContentDigest(bytes, block, directory, eocd);
                string fingerprint = VerifySigner(v2, contentDigest, false, v3 != null);
                if (v3 != null)
                    Require(VerifySigner(v3, contentDigest, true, false) == fingerprint,
                        "APK v2 and v3 signer certificates differ.");
                var result = ReadManifest(bytes, U16(bytes, eocd + 10));
                result.Certificate = fingerprint;
                return result;
            }
        }

        private static int EndOfDirectory(byte[] bytes)
        {
            for (int at = bytes.Length - 22; at >= Math.Max(0, bytes.Length - 65557); at--)
            {
                if (U32(bytes, at) != 0x06054b50 || U16(bytes, at + 20) != bytes.Length - at - 22) continue;
                Require(U32(bytes, at + 4) == 0 && U16(bytes, at + 8) == U16(bytes, at + 10)
                    && U16(bytes, at + 10) < 65535, "Split or ZIP64 APK is unsupported.");
                return at;
            }
            throw new InvalidDataException("APK central directory is missing.");
        }

        private static int SigningBlock(byte[] bytes, int directory)
        {
            Require(Encoding.ASCII.GetString(bytes, directory - 16, 16) == "APK Sig Block 42", "APK v2 signing block is missing.");
            long length = BitConverter.ToInt64(bytes, directory - 24);
            Require(length >= 24 && length <= directory - 8, "Invalid APK signing block size.");
            int block = directory - (int)length - 8;
            Require(BitConverter.ToInt64(bytes, block) == length, "APK signing block sizes disagree.");
            return block;
        }

        // Strict subset of the AOSP signing schemes: one RSA signer, no lineage or multiple SDK ranges.
        private static void SigningRecords(byte[] bytes, int block, int directory, out byte[] v2, out byte[] v3)
        {
            v2 = v3 = null;
            bool paddingSeen = false;
            int end = directory - 24;
            for (int at = block + 8; at < end;)
            {
                Require(end - at >= 12, "Truncated APK signing block.");
                long length = BitConverter.ToInt64(bytes, at);
                Require(length >= 4 && length <= end - at - 8, "Invalid APK scheme record length.");
                uint id = U32(bytes, at + 8);
                int payloadLength = (int)length - 4;
                at += 12;
                if (id == 0x7109871a)
                {
                    Require(v2 == null && payloadLength <= 128 * 1024, "Repeated or oversized APK v2 record.");
                    v2 = Slice(bytes, at, payloadLength);
                }
                else if (id == 0xf05368c0)
                {
                    Require(v3 == null && payloadLength <= 128 * 1024, "Repeated or oversized APK v3 record.");
                    v3 = Slice(bytes, at, payloadLength);
                }
                else
                {
                    Require(id == 0x42726577 && !paddingSeen, "APK contains an unsupported signing scheme or record.");
                    paddingSeen = true;
                    for (int i = at; i < at + payloadLength; i++)
                        Require(bytes[i] == 0, "Invalid APK signing padding.");
                }
                at += payloadLength;
            }
            Require(v2 != null, "APK v2 signer is missing.");
        }

        private static string VerifySigner(byte[] record, byte[] contentDigest, bool v3, bool hasV3)
        {
            var scheme = new Reader(record);
            var signers = new Reader(scheme.Field());
            scheme.End();
            var signer = new Reader(signers.Field());
            signers.End();
            byte[] signed = signer.Field();
            uint minSdk = 0, maxSdk = 0;
            if (v3)
            {
                minSdk = signer.Number();
                maxSdk = signer.Number();
                Require(minSdk >= 1 && minSdk <= 30 && maxSdk == int.MaxValue,
                    "APK v3 signer does not cover the supported Quest SDK range.");
            }
            var signatures = new Reader(signer.Field());
            byte[] publicKey = signer.Field();
            signer.End();
            var signature = new Reader(signatures.Field());
            signatures.End();
            Require(signature.Number() == RsaSha256, "APK signature must use RSA PKCS#1 with SHA-256.");
            byte[] value = signature.Field();
            signature.End();

            var signedFields = new Reader(signed);
            var digests = new Reader(signedFields.Field());
            var certificates = new Reader(signedFields.Field());
            if (v3)
                Require(signedFields.Number() == minSdk && signedFields.Number() == maxSdk,
                    "APK v3 signed SDK range differs from outer range.");
            var attributes = new Reader(signedFields.Field());
            if (!v3 && hasV3)
            {
                // v2 stripping protection is signed and must require the present v3 record.
                var attribute = new Reader(attributes.Field());
                Require(attribute.Number() == 0xbeeff00d && attribute.Number() == 3,
                    "APK v2 signing-scheme protection does not match v3.");
                attribute.End();
            }
            attributes.End(); // reject rotations, unhandled attributes and signing scheme stripping
            // apksigner can append a reserved, empty field for v2 signed data.
            if (!v3 && signedFields.Left == 4)
                Require(signedFields.Number() == 0, "APK v2 reserved field is not empty.");
            signedFields.End();
            var digest = new Reader(digests.Field());
            digests.End();
            Require(digest.Number() == RsaSha256, "APK digest algorithm does not match its signature.");
            byte[] expected = digest.Field();
            digest.End();
            byte[] certificate = certificates.Field();
            certificates.End();
            using (var cert = new X509Certificate2(certificate))
            using (var rsa = cert.GetRSAPublicKey())
            {
                Require(cert.RawData.SequenceEqual(certificate), "APK signer is not a single DER certificate.");
                Require(rsa != null && rsa.KeySize >= 2048 && Spki(cert).SequenceEqual(publicKey),
                    "APK public key does not match the signer certificate.");
                Require(rsa.VerifyData(signed, value, HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1),
                    "APK signer signature is invalid.");
            }
            Require(contentDigest.SequenceEqual(expected), "APK signed content digest differs.");
            using (var sha = SHA256.Create())
                return BitConverter.ToString(sha.ComputeHash(certificate)).Replace("-", "").ToLowerInvariant();
        }

        private static byte[] Spki(X509Certificate2 cert)
        {
            Require(cert.PublicKey.Oid.Value == "1.2.840.113549.1.1.1", "APK signer key is not RSA.");
            byte[] oid = { 0x06, 0x09, 0x2a, 0x86, 0x48, 0x86, 0xf7, 0x0d, 1, 1, 1 };
            byte[] algorithm = Der(0x30, oid.Concat(cert.PublicKey.EncodedParameters.RawData).ToArray());
            byte[] bits = Der(0x03, new byte[] { 0 }.Concat(cert.GetPublicKey()).ToArray());
            return Der(0x30, algorithm.Concat(bits).ToArray());
        }

        private static byte[] Der(byte tag, byte[] payload)
        {
            int length = payload.Length;
            byte[] header = length < 128 ? new[] { tag, (byte)length }
                : length <= 255 ? new[] { tag, (byte)0x81, (byte)length }
                : new[] { tag, (byte)0x82, (byte)(length >> 8), (byte)length };
            return header.Concat(payload).ToArray();
        }

        private static byte[] ContentDigest(byte[] apk, int block, int directory, int eocd)
        {
            byte[] end = Slice(apk, eocd, apk.Length - eocd);
            Buffer.BlockCopy(BitConverter.GetBytes(block), 0, end, 16, 4);
            var pieces = new List<byte[]>();
            using (var sha = SHA256.Create())
            {
                DigestSection(sha, apk, 0, block, pieces);
                DigestSection(sha, apk, directory, eocd - directory, pieces);
                DigestSection(sha, end, 0, end.Length, pieces);
                return sha.ComputeHash(new byte[] { 0x5a }.Concat(BitConverter.GetBytes(pieces.Count))
                    .Concat(pieces.SelectMany(piece => piece)).ToArray());
            }
        }

        private static void DigestSection(SHA256 sha, byte[] data, int at, int count, List<byte[]> pieces)
        {
            var chunk = new byte[ChunkSize + 5];
            chunk[0] = 0xa5;
            while (count > 0)
            {
                int size = Math.Min(count, ChunkSize);
                Buffer.BlockCopy(BitConverter.GetBytes(size), 0, chunk, 1, 4);
                Buffer.BlockCopy(data, at, chunk, 5, size);
                pieces.Add(sha.ComputeHash(chunk, 0, size + 5));
                at += size;
                count -= size;
            }
        }

        private static Apk ReadManifest(byte[] bytes, int count)
        {
            using (var archive = new ZipArchive(new MemoryStream(bytes, false), ZipArchiveMode.Read))
            {
                var names = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
                Require(archive.Entries.Count == count, "APK directory entry count differs.");
                foreach (var entry in archive.Entries)
                {
                    Require(names.Add(entry.FullName) && entry.FullName.All(c => !char.IsControl(c))
                        && entry.FullName.IndexOfAny(new[] { ':', '\\' }) < 0
                        && entry.FullName.TrimEnd('/').Split('/').All(part => part.Length != 0 && part != "." && part != ".."),
                        "Invalid or duplicate APK member name.");
                }
                Require(names.Contains("classes.dex") && names.Contains("lib/arm64-v8a/libqhycamera.so")
                    && names.Contains("lib/arm64-v8a/libusb1.0.so") && names.Contains("lib/arm64-v8a/libc++_shared.so")
                    && names.All(name => !name.StartsWith("lib/", StringComparison.OrdinalIgnoreCase)
                        || name == "lib/" || name.StartsWith("lib/arm64-v8a/", StringComparison.Ordinal)),
                    "APK is missing the required ARM64 payload.");
                var native = archive.GetEntry("lib/arm64-v8a/libqhycamera.so");
                Require(native != null, "APK camera library is missing.");
                using (var stream = new BinaryReader(native.Open()))
                {
                    byte[] header = stream.ReadBytes(20);
                    Require(header.Length == 20 && U32(header, 0) == 0x464c457f && header[4] == 2
                        && header[5] == 1 && U16(header, 16) == 3 && U16(header, 18) == 183,
                        "Camera library is not an AArch64 ELF shared object.");
                }
                var manifest = archive.GetEntry("AndroidManifest.xml");
                Require(manifest != null && manifest.Length > 8 && manifest.Length <= 256 * 1024, "APK manifest is missing or oversized.");
                using (var data = new BinaryReader(manifest.Open()))
                    return AndroidManifest.Read(data.ReadBytes((int)manifest.Length));
            }
        }
    }
}