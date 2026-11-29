using System.Text;
using AzCloak;

if (args.Length != 2) throw new ArgumentException("Two synthetic PNG files required.");
var first = File.ReadAllBytes(args[0]);
var second = File.ReadAllBytes(args[1]);
foreach (int flags in new[] {1, 2, 4, 8, 16, 31, 63})
{
    var marker = ConsentRecord.Marker(flags);
    var signed = ConsentRecord.Seal(first, marker, false);
    var check = ConsentRecord.Inspect(signed, []);
    if (!check.Valid) throw new InvalidOperationException(check.Report);
    var xml = ConsentRecord.Transform(1, signed);
    var transplanted = ConsentRecord.Inspect(ConsentRecord.Transform(2, second, xml), []);
    if (transplanted.Valid || !transplanted.Report.Contains("Content modified") ||
        !transplanted.Report.Contains("Signature valid"))
        throw new InvalidOperationException("Wrong image was accepted.");
    var tampered = Encoding.UTF8.GetBytes(Encoding.UTF8.GetString(xml)
        .Replace(flags == 63 ? "NOT GRANTED" : "The issuer prohibits", "GRANTED", StringComparison.Ordinal));
    var tamperCheck = ConsentRecord.Inspect(ConsentRecord.Transform(2, first, tampered), []);
    if (tamperCheck.Valid || !tamperCheck.Report.Contains("Signature invalid"))
        throw new InvalidOperationException("Changed declaration was accepted.");
    signed = ConsentRecord.Seal(first, marker, true);
    if (!ConsentRecord.Inspect(signed, marker).Valid || ConsentRecord.Inspect(signed, []).Valid)
        throw new InvalidOperationException("Marker requirement mismatch.");
}
Console.WriteLine("Windows CNG signing, seven flag sets, signature tamper and image binding passed.");
