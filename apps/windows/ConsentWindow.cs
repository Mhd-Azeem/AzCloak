using Microsoft.Win32;
using System.Diagnostics;
using System.IO;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace AzCloak;

public partial class MainWindow
{
    private string[] consentPaths = [];
    private CancellationTokenSource? consentCancellation;

    private static readonly string ImageFilter = "Images|*.png;*.jpg;*.jpeg;*.webp";

    private void SelectConsent(object sender, RoutedEventArgs e)
    {
        var dialog = new OpenFileDialog { Filter = ImageFilter, Multiselect = true };
        if (dialog.ShowDialog(this) == true) SetConsentFiles(dialog.FileNames);
    }

    private void DropConsent(object sender, DragEventArgs e)
    {
        if (consentCancellation != null) return;
        if (e.Data.GetData(DataFormats.FileDrop) is string[] files) SetConsentFiles(files);
        e.Handled = true;
    }

    private void SetConsentFiles(string[] paths)
    {
        consentPaths = paths;
        ConsentFiles.Text = $"{paths.Length} image file(s) selected";
        ConsentRun.IsEnabled = ConsentMaximum.IsEnabled = paths.Length > 0;
    }

    private async void RunConsent(object sender, RoutedEventArgs e)
    {
        bool maximumPreset = ReferenceEquals(sender, ConsentMaximum);
        if (cancellation != null || consentCancellation != null) return;
        var options = new[] { ConsentEdit, ConsentSwap, ConsentDeepfake, ConsentTrain, ConsentManipulate };
        int mask = 0;
        for (int i = 0; i < options.Length; i++)
            if (options[i].IsChecked == true) mask |= 1 << i;
        int method = maximumPreset ? 5 : ConsentMethod.SelectedIndex;
        if (ConsentUniversal.IsChecked == true || method >= 3) mask = 63;
        if (mask == 0) { ConsentStatus.Text = "Select at least one restriction."; return; }
        var dialog = new OpenFolderDialog { Title = "Select Consent Shield export folder" };
        if (dialog.ShowDialog(this) != true) return;
        using var cancellationSource = new CancellationTokenSource();
        consentCancellation = cancellationSource;
        ConsentRun.IsEnabled = ConsentMaximum.IsEnabled = ConsentSelect.IsEnabled = false;
        ConsentCancel.IsEnabled = true;
        int visibility = PixelVisibility.SelectedIndex;
        int? cloak = maximumPreset ? 3 : ConsentCombined.IsChecked == true ? Modes.SelectedIndex : null;
        int completed = 0;
        var failures = new List<string>();
        string report = "";
        try
        {
            foreach (var path in consentPaths)
            {
                if (cancellationSource.IsCancellationRequested) break;
                ConsentStatus.Text = $"Processing {Path.GetFileName(path)} · {completed}/{consentPaths.Length} saved";
                try
                {
                    var result = await Task.Run(() => ExportConsent(path, dialog.FolderName, mask,
                        method, cloak, visibility, cancellationSource.Token));
                    report = result.Report;
                    History.Items.Insert(0, result.Name);
                    while (History.Items.Count > 50) History.Items.RemoveAt(50);
                    completed++;
                }
                catch (OperationCanceledException) { break; }
                catch (Exception error) { failures.Add($"{Path.GetFileName(path)}: {error.Message}"); }
            }
            try { PersistHistory(); }
            catch (Exception error) { failures.Add(error.Message); }
            ConsentStatus.Text = $"{completed}/{consentPaths.Length} saved · {failures.Count} errors" +
                (cancellationSource.IsCancellationRequested ? " · Cancelled" : "") +
                "\n" + report + "\n" + string.Join("\n", failures.Take(5));
        }
        finally
        {
            consentCancellation = null;
            ConsentRun.IsEnabled = ConsentMaximum.IsEnabled = ConsentSelect.IsEnabled = true;
            ConsentCancel.IsEnabled = false;
        }
    }

    private void CancelConsent(object sender, RoutedEventArgs e) => consentCancellation?.Cancel();

    private async void VerifyConsent(object sender, RoutedEventArgs e)
    {
        if (sender is not System.Windows.Controls.Button button) return;
        var dialog = new OpenFileDialog { Filter = ImageFilter, Title = "Open image for consent verification" };
        if (dialog.ShowDialog(this) != true) return;
        button.IsEnabled = false;
        ConsentVerification.Text = "Reading consent restrictions…";
        try
        {
            ConsentVerification.Text = await Task.Run(() =>
            {
                var bytes = ReadConsentFile(dialog.FileName);
                var decoded = DecodeConsent(bytes);
                return ConsentRecord.Inspect(bytes, ConsentRecord.Transform(4, decoded.Bytes)).Report;
            });
        }
        catch (Exception error) { ConsentVerification.Text = error.Message; }
        finally { button.IsEnabled = true; }
    }

    private static byte[] ReadConsentFile(string path)
    {
        using var file = File.OpenRead(path);
        if (file.Length > 64 * 1024 * 1024) throw new InvalidDataException("Image file exceeds 64 MiB.");
        var bytes = new byte[(int)file.Length];
        file.ReadExactly(bytes);
        return bytes;
    }

    private static (int Width, int Height, byte[] Bytes) DecodeConsent(byte[] data)
    {
        using var stream = new MemoryStream(data, false);
        var frame = BitmapDecoder.Create(stream, BitmapCreateOptions.PreservePixelFormat,
            BitmapCacheOption.OnDemand).Frames[0];
        BitmapSource oriented = ApplyOrientation(frame);
        int width = oriented.PixelWidth, height = oriented.PixelHeight;
        if ((long)width * height > 16_000_000) throw new InvalidDataException("Image exceeds 16 megapixels.");
        var image = new FormatConvertedBitmap(oriented, PixelFormats.Bgra32, null, 0);
        var bytes = new byte[width * height * 4];
        image.CopyPixels(bytes, width * 4, 0);
        SwapRedAndBlue(bytes);
        return (width, height, bytes);
    }

    private static (string Name, string Report) ExportConsent(string path, string folder,
        int mask, int method, int? cloak, int visibility, CancellationToken token)
    {
        var clock = Stopwatch.StartNew();
        var input = ReadConsentFile(path);
        var before = DecodeConsent(input);
        byte[] marker = ConsentRecord.Marker(mask);
        bool maximum = method == 5;
        bool pixel = method is 3 or 4;
        bool watermark = method is 1 or 2 or 4, signed = method is not (1 or 3);
        bool rasterChanged = maximum || pixel || watermark || cloak != null;
        int? appliedCloak = null;
        bool optical = false;
        if ((pixel || maximum) && (ConsentRecord.Transform(1, input).Length != 0 ||
            ConsentRecord.Transform(4, before.Bytes).Length != 0))
            throw new InvalidOperationException("Select the original without AZ Consent. Pixel changes could invalidate its existing signature or marker.");
        byte[] expected = rasterChanged ? (byte[])before.Bytes.Clone() : before.Bytes;
        token.ThrowIfCancellationRequested();
        if (cloak is int mode)
        {
            int[] profiles = maximum ? [3, 2, 1, 0] : [mode];
            foreach (int profile in profiles)
            {
                token.ThrowIfCancellationRequested();
                var metrics = new double[3];
                int status = process(expected, before.Width, before.Height, profile,
                    (_, _) => token.IsCancellationRequested ? 0 : 1, metrics);
                token.ThrowIfCancellationRequested();
                if (status < 0) throw new InvalidOperationException("AI cloak processing failed.");
                if (metrics[2] > 0)
                {
                    appliedCloak = profile;
                    break;
                }
                before.Bytes.CopyTo(expected, 0);
            }
            if (appliedCloak == null && !maximum)
                throw new InvalidOperationException("No valid AI cloak candidate. Choose Consent Shield Only.");
        }
        if (maximum)
        {
            token.ThrowIfCancellationRequested();
            byte[] options = [.. PixelDimensions(before.Width, before.Height, 2), .. marker, .. before.Bytes];
            var candidate = ConsentRecord.Transform(11, expected, options);
            optical = (candidate[0] & 4) != 0;
            watermark = (candidate[0] & 1) != 0;
            pixel = (candidate[0] & 2) != 0;
            visibility = candidate[1];
            expected = candidate[2..];
            rasterChanged = appliedCloak != null || pixel || watermark || optical;
        }
        if (pixel && !maximum)
            expected = ConsentRecord.Transform(7, expected, PixelDimensions(before.Width, before.Height, visibility));
        if (watermark && !maximum)
        {
            var marked = ConsentRecord.Transform(3, expected, marker);
            for (int i = 2; i < marked.Length; i += 4)
                if (!pixel && Math.Abs(marked[i] - before.Bytes[i]) > 3)
                    marked[i] = checked((byte)(2 * expected[i] - marked[i]));
            expected = marked;
        }
        token.ThrowIfCancellationRequested();
        string ext = rasterChanged || input[0] == 137 ? ".png" : input[0] == 255 ? ".jpg" : ".webp";
        byte[] encoded = input;
        if (rasterChanged)
        {
            using var buffer = new MemoryStream();
            var encoder = new PngBitmapEncoder();
            encoder.Frames.Add(BitmapFrame.Create(MakeBitmap(expected, before.Width, before.Height)));
            encoder.Save(buffer);
            encoded = buffer.ToArray();
        }
        byte[] output = signed ? ConsentRecord.Seal(encoded, marker, watermark) : encoded;
        string name = $"AZ-Consent-{Guid.NewGuid():N}{ext}";
        string destination = Path.Combine(folder, name);
        string pending = destination + ".partial";
        try
        {
            using (var file = new FileStream(pending, FileMode.CreateNew)) file.Write(output);
            var actual = ReadConsentFile(pending);
            var decoded = DecodeConsent(actual);
            if (decoded.Width != before.Width || decoded.Height != before.Height ||
                !decoded.Bytes.AsSpan().SequenceEqual(expected))
                throw new InvalidDataException("Export changed resolution or decoded pixels.");
            var fields = new double[17];
            if (rasterChanged)
            {
                if (verify_pair(before.Bytes, decoded.Bytes, before.Width, before.Height, fields) != 0)
                    throw new InvalidDataException("Image quality calculation failed.");
                bool valid = pixel || maximum ? fields[0] >= 0.99 && fields[1] >= 40 && fields[7] == 1 &&
                    fields[6] + 0.05 >= fields[5] * 0.98 : fields[8] == 1;
                if (!valid) throw new InvalidDataException("Final export failed visual quality requirements. Try a lower visibility setting.");
            }
            var recovered = ConsentRecord.Transform(4, decoded.Bytes);
            if (watermark && !recovered.AsSpan().SequenceEqual(marker))
                throw new InvalidDataException("Watermark did not survive export.");
            var inspection = ConsentRecord.Inspect(actual, recovered);
            if (signed && !inspection.Valid) throw new InvalidDataException(inspection.Report);
            token.ThrowIfCancellationRequested();
            File.Move(pending, destination);
            string quality = rasterChanged ? $"SSIM {fields[0]:F5} · PSNR {fields[1]:F2} dB" :
                "SSIM 1.00000 · PSNR ∞ (identical decoded pixels)";
            var visibilityName = pixel ? new[] { "Minimal", "Balanced", "Maximum" }[visibility] : "omitted";
            var cloakName = appliedCloak is int profileUsed
                ? new[] { "Light", "Balanced", "Strong", "Maximum", "Auto" }[profileUsed] : "no valid candidate";
            var headline = maximum ? $"Maximum Protection\nSigned consent: verified · Pixel notice: {visibilityName} · " +
                $"Optical consent: {(optical ? "applied" : "omitted")} · " +
                $"Watermark: {(watermark ? "verified" : "omitted")} · AI cloak: {cloakName}\n" +
                "External AI recognition and compliance have not been verified."
                : pixel ? "Pixel notice saved and pixels verified. Readability has not been verified for this export."
                : "Consent restrictions have been embedded and locally verified.";
            return (name, headline + "\n" +
                $"{before.Width} × {before.Height} preserved · {ext[1..].ToUpperInvariant()} · {clock.Elapsed.TotalSeconds:F2} s\n" +
                quality + (signed || watermark ? "\n" + inspection.Report : ""));
        }
        finally { if (File.Exists(pending)) File.Delete(pending); }
    }
}
