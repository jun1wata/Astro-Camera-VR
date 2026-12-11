using System;
using System.Text;

namespace AstroRelease
{
    internal static class AndroidManifest
    {
        const uint None = 0xffffffff;
        const string Namespace = "http://schemas.android.com/apk/res/android";

        internal static Apk Read(byte[] xml)
        {
            Apk.Require(Apk.U32(xml, 0) == 0x00080003 && Apk.Size(xml, 4) == xml.Length, "Invalid binary Android manifest.");
            Strings strings = null;
            for (int at = 8; at < xml.Length;)
            {
                int type = Apk.U16(xml, at);
                int header = Apk.U16(xml, at + 2);
                int bytes = Apk.Size(xml, at + 4);
                Apk.Require(header >= 8 && bytes >= header && bytes <= xml.Length - at, "Invalid manifest chunk.");
                if (type == 1)
                {
                    Apk.Require(strings == null && header >= 28, "Invalid manifest string pool.");
                    strings = new Strings(xml, at, header, bytes);
                }
                if (type == 0x0102)
                {
                    Apk.Require(strings != null && header == 16 && bytes >= 36, "Invalid manifest start element.");
                    return ManifestElement(xml, at + header, at + bytes, strings);
                }
                at += bytes;
            }
            throw new System.IO.InvalidDataException("The manifest start element is missing.");
        }

        private static Apk ManifestElement(byte[] xml, int start, int end, Strings strings)
        {
            Apk.Require(Apk.U32(xml, start) == None && strings.Get(Apk.U32(xml, start + 4)) == "manifest", "APK XML root is not manifest.");
            int first = Apk.U16(xml, start + 8);
            int width = Apk.U16(xml, start + 10);
            int count = Apk.U16(xml, start + 12);
            Apk.Require(first >= 20 && width == 20 && first + width * count <= end - start, "Invalid manifest attributes.");
            var result = new Apk();
            for (int i = 0; i < count; i++)
            {
                int at = start + first + width * i;
                uint ns = Apk.U32(xml, at);
                string name = strings.Get(Apk.U32(xml, at + 4));
                int type = xml[at + 15];
                uint value = Apk.U32(xml, at + 16);
                Apk.Require(Apk.U16(xml, at + 12) == 8, "Invalid manifest attribute type.");
                if (ns == None && name == "package")
                {
                    Apk.Require(result.Package == null && type == 3, "Invalid manifest package attribute.");
                    result.Package = strings.Get(value);
                }
                if (ns != None && strings.Get(ns) == Namespace)
                {
                    if (name == "versionCode")
                    {
                        Apk.Require(result.VersionCode == 0 && type == 0x10 && value > 0 && value <= int.MaxValue,
                            "Invalid manifest versionCode.");
                        result.VersionCode = (int)value;
                    }
                    if (name == "versionCodeMajor") Apk.Require(value == 0, "Unsupported versionCodeMajor.");
                    if (name == "versionName")
                    {
                        Apk.Require(result.VersionName == null && type == 3, "Invalid manifest versionName.");
                        result.VersionName = strings.Get(value);
                    }
                }
            }
            Apk.Require(!string.IsNullOrEmpty(result.Package) && result.VersionCode > 0
                && !string.IsNullOrEmpty(result.VersionName), "Required APK manifest identity is missing.");
            return result;
        }

        private sealed class Strings
        {
            readonly byte[] data;
            readonly int offsets;
            readonly int count;
            readonly int start;
            readonly int end;
            readonly bool utf8;

            internal Strings(byte[] data, int offset, int header, int size)
            {
                this.data = data;
                offsets = offset + header;
                count = Apk.Size(data, offset + 8);
                utf8 = (Apk.U32(data, offset + 16) & 0x100) != 0;
                int stringsAt = Apk.Size(data, offset + 20);
                int stylesAt = Apk.Size(data, offset + 24);
                Apk.Require(stringsAt >= header && stringsAt <= size && count <= (stringsAt - header) / 4
                    && (stylesAt == 0 || (stylesAt >= stringsAt && stylesAt <= size)), "Invalid manifest string offsets.");
                start = offset + stringsAt;
                end = offset + (stylesAt == 0 ? size : stylesAt);
            }

            internal string Get(uint index)
            {
                Apk.Require(index < count, "Invalid manifest string index.");
                int delta = Apk.Size(data, offsets + 4 * (int)index);
                Apk.Require(delta < end - start, "Manifest string is out of bounds.");
                int at = start + delta;
                if (utf8)
                {
                    int characters = Read8(ref at);
                    int bytes = Read8(ref at);
                    Apk.Require(bytes < end - at && data[at + bytes] == 0, "Truncated UTF-8 manifest string.");
                    string value = new UTF8Encoding(false, true).GetString(data, at, bytes);
                    Apk.Require(value.Length == characters, "Manifest UTF-8 length differs.");
                    return value;
                }
                int chars = Read16(ref at);
                if ((chars & 0x8000) != 0) chars = ((chars & 0x7fff) << 16) | Read16(ref at);
                Apk.Require(chars <= (end - at - 2) / 2 && Apk.U16(data, at + 2 * chars) == 0, "Truncated UTF-16 manifest string.");
                return new UnicodeEncoding(false, false, true).GetString(data, at, 2 * chars);
            }

            private int Read8(ref int at)
            {
                Apk.Require(at < end, "Truncated manifest string length.");
                int count = data[at++];
                if (count < 128) return count;
                Apk.Require(at < end, "Truncated manifest string length.");
                return ((count & 127) << 8) | data[at++];
            }

            private int Read16(ref int at)
            {
                Apk.Require(at <= end - 2, "Truncated manifest string length.");
                int count = Apk.U16(data, at);
                at += 2;
                return count;
            }
        }
    }
}