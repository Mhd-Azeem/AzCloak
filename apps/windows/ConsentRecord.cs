using System.Globalization;
using System.IO;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;

namespace AzCloak;

internal static class ConsentRecord
{
    internal static readonly string[] Restrictions = [
        "AI image editing", "face swapping", "deepfake generation",
        "AI model training, fine-tuning or dataset inclusion", "unauthorized manipulation"
    ];
    private const string KeyName = "AZ.Cloak.Consent.ES256.v1";
    private const string Namespace = "https://aztechnova.pages.dev/ns/consent/1.0/";
    private static readonly object KeyLock = new();
    private const DSASignatureFormat Der = DSASignatureFormat.Rfc3279DerSequence;

    [DllImport("azcloak_native", CallingConvention = CallingConvention.Cdecl)]
    private static extern int consent_transform(int operation, byte[] input, int length,
        byte[] options, int optionsLength, out IntPtr result);

    [DllImport("azcloak_native", CallingConvention = CallingConvention.Cdecl)]
    private static extern void consent_free(IntPtr result);

    internal static byte[] Transform(int operation, byte[] input, byte[]? options = null)
    {
        options ??= [];
        int length = consent_transform(operation, input, input.Length, options, options.Length, out var result);
        if (length < 0) throw new InvalidDataException(
            "Unsupported or damaged image, unrelated XMP, or insufficient opaque pixels for the selected marker.");
        try
        {
            byte[] output = new byte[length];
            if (length > 0) Marshal.Copy(result, output, 0, length);
            return output;
        }
        finally { if (result != IntPtr.Zero) consent_free(result); }
    }

    private static string Hex(ReadOnlySpan<byte> bytes) => Convert.ToHexString(bytes).ToLowerInvariant();
    private static string Hash(byte[] bytes) => Hex(SHA256.HashData(bytes));
    internal static byte[] Marker(int flags)
    {
        var bytes = RandomNumberGenerator.GetBytes(9);
        bytes[0] = checked((byte)flags);
        return bytes;
    }
    private static IEnumerable<string> Flags(int mask) =>
        Restrictions.Where((_, index) => (mask & (1 << index)) != 0);

    private static string Protocol(int mask) => mask == 63 ? "2" : "1";
    private static bool ValidMask(int mask) => mask is >= 1 and <= 31 or 63;

    private static string Declaration(int mask)
    {
        if (mask == 63) return Encoding.UTF8.GetString(Transform(5, []));
        var terms = Flags(mask).Select(x => x.StartsWith("AI model training", StringComparison.Ordinal)
            ? "AI model training" : x).ToArray();
        string selection = terms.Length == 1 ? terms[0] : string.Join(", ", terms[..^1]) + " and " + terms[^1];
        return $"This image contains a digital consent restriction. The issuer prohibits {selection} without explicit permission.";
    }

    private static string Packet(string[] fields, string signature) =>
        "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">" +
        $"<rdf:Description rdf:about=\"\" xmlns:az=\"{Namespace}\">" +
        $"<az:Protocol>{fields[0]}</az:Protocol><az:Identifier>{fields[1]}</az:Identifier>" +
        $"<az:Restrictions>{fields[2]}</az:Restrictions><az:Created>{fields[3]}</az:Created>" +
        $"<az:Issuer>{fields[4]}</az:Issuer><az:Application>{fields[5]}</az:Application>" +
        $"<az:Declaration>{Declaration(int.Parse(fields[2], CultureInfo.InvariantCulture))}</az:Declaration>" +
        (fields[0] == "2" ? Encoding.UTF8.GetString(Transform(6, [])) : "") +
        $"<az:Algorithm>ECDSA-P256-SHA256</az:Algorithm><az:ImageDigest>{fields[6]}</az:ImageDigest>" +
        $"<az:ConsentRecord>{Convert.ToBase64String(Encoding.UTF8.GetBytes(string.Join('\n', fields)))}</az:ConsentRecord>" +
        $"<az:Signature>{signature}</az:Signature></rdf:Description></rdf:RDF></x:xmpmeta>";

    private static CngKey SigningKey()
    {
        lock (KeyLock)
        {
            var provider = CngProvider.MicrosoftSoftwareKeyStorageProvider;
            if (CngKey.Exists(KeyName, provider)) return CngKey.Open(KeyName, provider);
            return CngKey.Create(CngAlgorithm.ECDsaP256, KeyName, new CngKeyCreationParameters
            {
                Provider = provider,
                ExportPolicy = CngExportPolicies.None,
                KeyUsage = CngKeyUsages.Signing
            });
        }
    }

    internal static byte[] Seal(byte[] image, byte[] marker, bool watermarked)
    {
        var canonical = Transform(0, image);
        using var key = SigningKey();
        using var signer = new ECDsaCng(key);
        byte[] publicKey = signer.ExportSubjectPublicKeyInfo();
        string[] fields = [Protocol(marker[0]), Hex(marker.AsSpan(1)), marker[0].ToString(CultureInfo.InvariantCulture),
            DateTime.UtcNow.ToString("yyyy-MM-dd'T'HH:mm:ss'Z'", CultureInfo.InvariantCulture),
            Hash(publicKey), "0.5.0", Hash(canonical), Convert.ToBase64String(publicKey),
            watermarked ? "1" : "0"];
        var signature = Convert.ToBase64String(signer.SignData(
            Encoding.UTF8.GetBytes(string.Join('\n', fields)), HashAlgorithmName.SHA256, Der));
        return Transform(2, image, Encoding.UTF8.GetBytes(Packet(fields, signature)));
    }

    internal readonly record struct Inspection(bool Valid, string Report);

    internal static Inspection Inspect(byte[] image, byte[] recovered)
    {
        string watermark = recovered.Length == 9
            ? $"Watermark detected, format {Protocol(recovered[0])}. Marker ID: {Hex(recovered.AsSpan(1))}\n{(recovered[0] == 63 ? "Editing consent: NOT GRANTED · all image modifications · AI training prohibited · explicit authorization required" : string.Join("\n", Flags(recovered[0])))}"
            : "Watermark not detected";
        string xml;
        try { xml = Encoding.UTF8.GetString(Transform(1, image)); }
        catch (InvalidDataException) { return new(false, $"Metadata verification unsupported or damaged\n{watermark}"); }
        if (xml.Length == 0)
            return new(false, recovered.Length == 9
                ? $"Partial restriction recovery · metadata missing · unsigned watermark\n{watermark}"
                : $"No supported restriction detected · metadata missing\n{watermark}\nAbsence does not grant permission.");
        try
        {
            string Read(string tag)
            {
                var match = Regex.Match(xml, $"<az:{tag}>([A-Za-z0-9+/=]+)</az:{tag}>");
                return match.Success ? match.Groups[1].Value : throw new FormatException();
            }
            byte[] payload = Convert.FromBase64String(Read("ConsentRecord"));
            var fields = Encoding.UTF8.GetString(payload).Split('\n');
            if (fields.Length != 9 || !Regex.IsMatch(fields[1], "^[0-9a-f]{16}$") ||
                !int.TryParse(fields[2], out int mask) || !ValidMask(mask) || fields[0] != Protocol(mask) ||
                fields[8] is not ("0" or "1")) throw new FormatException();
            _ = DateTimeOffset.ParseExact(fields[3], "yyyy-MM-dd'T'HH:mm:ss'Z'", CultureInfo.InvariantCulture);
            byte[] publicKey = Convert.FromBase64String(fields[7]);
            string signature = Read("Signature");
            using var verifier = ECDsa.Create();
            verifier.ImportSubjectPublicKeyInfo(publicKey, out int read);
            bool valid = read == publicKey.Length && verifier.KeySize == 256 &&
                Packet(fields, signature) == xml && Hash(publicKey) == fields[4] &&
                verifier.VerifyData(payload, Convert.FromBase64String(signature), HashAlgorithmName.SHA256, Der);
            bool unchanged = Hash(Transform(0, image)) == fields[6];
            bool markerValid = fields[8] == "0" || (recovered.Length == 9 && recovered[0] == mask &&
                Hex(recovered.AsSpan(1)) == fields[1]);
            return new(valid && unchanged && markerValid,
                $"Restriction detected · XMP found\nID {fields[1]} · record {fields[0]} · app {fields[5]}\n{fields[3]}\n" +
                $"Issuer key {fields[4]}\n{Declaration(mask)}\n" +
                (valid ? "Signature valid · local signing key\n" : "Signature invalid\n") +
                (unchanged ? "Image content matches\n" : "Content modified\n") +
                watermark + "\nContent Credentials unsupported");
        }
        catch (Exception error) when (error is FormatException or CryptographicException or InvalidDataException)
        {
            return new(false, $"Restriction metadata found · signature invalid or format unsupported\n{watermark}");
        }
    }
}
