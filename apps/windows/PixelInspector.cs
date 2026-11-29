using Microsoft.Win32;
using System.Buffers.Binary;
using System.Diagnostics;
using System.IO;
using System.Windows;
using System.Windows.Media.Imaging;

namespace AzCloak;

public partial class MainWindow
{
    private string? pixelSource;
    private BitmapSource? pixelInput;
    private bool pixelFull;
    private string? pixelOcrPath;
    private CancellationTokenSource? pixelOcrCancellation;
    private int pixelViewRequest;

    private static byte[] PixelDimensions(int width, int height, int visibility)
    {
        var header = new byte[9];
        BinaryPrimitives.WriteInt32LittleEndian(header, width);
        BinaryPrimitives.WriteInt32LittleEndian(header.AsSpan(4), height);
        header[8] = checked((byte)visibility);
        return header;
    }

    private void OpenPixel(object sender, RoutedEventArgs e)
    {
        var picker = new OpenFileDialog { Filter = ImageFilter };
        if (picker.ShowDialog(this) != true) return;
        pixelSource = picker.FileName;
        LoadPixelView(0);
    }

    private void FullPixels(object sender, RoutedEventArgs e) => LoadPixelView(0);
    private void RawPixels(object sender, RoutedEventArgs e) => LoadPixelView(1);
    private void EnhancedPixels(object sender, RoutedEventArgs e) => LoadPixelView(2);

    private async void LoadPixelView(int view)
    {
        if (pixelSource is not string source || pixelOcrCancellation != null) return;
        int request = ++pixelViewRequest;
        pixelInput = null;
        PixelImage.Source = null;
        PixelReadout.Text = "Loading view…";
        try
        {
            var image = await Task.Run(() =>
            {
                var decoded = DecodeConsent(ReadConsentFile(source));
                BitmapSource result;
                if (view == 0) result = MakeBitmap(decoded.Bytes, decoded.Width, decoded.Height);
                else
                {
                    var crop = ConsentRecord.Transform(view == 2 ? 10 : 8, decoded.Bytes,
                        PixelDimensions(decoded.Width, decoded.Height, 0));
                    result = MakeBitmap(crop[8..], BinaryPrimitives.ReadInt32LittleEndian(crop),
                        BinaryPrimitives.ReadInt32LittleEndian(crop.AsSpan(4)));
                }
                result.Freeze();
                return result;
            });
            if (request != pixelViewRequest) return;
            pixelFull = view == 0;
            pixelInput = image;
            PixelImage.Source = pixelFull ? Shrink(image) : image;
            PixelReadout.Text = $"{image.PixelWidth} × {image.PixelHeight} OCR input";
        }
        catch (Exception error) { if (request == pixelViewRequest) PixelReadout.Text = error.Message; }
    }

    private async void ComparePixels(object sender, RoutedEventArgs e)
    {
        if (pixelSource is not string source || pixelOcrCancellation != null) return;
        var picker = new OpenFileDialog { Filter = ImageFilter, Title = "Select the matching original" };
        if (picker.ShowDialog(this) != true) return;
        string original = picker.FileName;
        try { PixelReadout.Text = (await Task.Run(() => VerifyFiles(original, source))).Report; }
        catch (Exception error) { PixelReadout.Text = error.Message; }
    }

    private void ChoosePixelOcr(object sender, RoutedEventArgs e)
    {
        var picker = new OpenFileDialog { Filter = "Tesseract executable|tesseract.exe", Title = "Select installed Tesseract" };
        if (picker.ShowDialog(this) == true) pixelOcrPath = picker.FileName;
    }

    private void CancelPixelOcr(object sender, RoutedEventArgs e) => pixelOcrCancellation?.Cancel();

    private async void ReadPixelText(object sender, RoutedEventArgs e)
    {
        if (pixelInput is not BitmapSource image || pixelOcrCancellation != null) return;
        string executable = pixelOcrPath ?? Path.Combine(Environment.GetFolderPath(
            Environment.SpecialFolder.ProgramFiles), "Tesseract-OCR", "tesseract.exe");
        if (!File.Exists(executable))
        {
            PixelReadout.Text = "Install Tesseract with English data, then choose its executable.";
            return;
        }
        using var cancellation = new CancellationTokenSource();
        pixelOcrCancellation = cancellation;
        StopPixelOcr.IsEnabled = true;
        PixelReadout.Text = "Running offline Tesseract…";
        bool full = pixelFull;
        try
        {
            string text = await Task.Run(() => RunTesseract(executable, image, full, cancellation.Token));
            PixelReadout.Text = string.IsNullOrWhiteSpace(text) ? "OCR found no text in this view." : "OCR transcript\n" + text.Trim();
        }
        catch (OperationCanceledException) { PixelReadout.Text = "OCR cancelled."; }
        catch (Exception error) { PixelReadout.Text = error.Message; }
        finally { pixelOcrCancellation = null; StopPixelOcr.IsEnabled = false; }
    }

    private static async Task<string> RunTesseract(string executable, BitmapSource image, bool full, CancellationToken cancellation)
    {
        var info = new ProcessStartInfo(executable)
        {
            RedirectStandardInput = true, RedirectStandardOutput = true, RedirectStandardError = true,
            UseShellExecute = false, CreateNoWindow = true
        };
        foreach (string arg in new[] { "stdin", "stdout", "-l", "eng", "--psm", full ? "11" : "6" })
            info.ArgumentList.Add(arg);
        info.Environment["OMP_THREAD_LIMIT"] = "1";
        using var process = Process.Start(info) ?? throw new InvalidOperationException("Could not start Tesseract.");
        using var registration = cancellation.Register(() =>
        {
            try { if (!process.HasExited) process.Kill(); }
            catch (InvalidOperationException) { }
        });
        var transcript = process.StandardOutput.ReadToEndAsync();
        var errors = process.StandardError.ReadToEndAsync();
        try
        {
            var encoder = new PngBitmapEncoder();
            encoder.Frames.Add(BitmapFrame.Create(image));
            using var buffer = new MemoryStream();
            encoder.Save(buffer);
            buffer.Position = 0;
            await buffer.CopyToAsync(process.StandardInput.BaseStream, cancellation);
        }
        catch (IOException) when (cancellation.IsCancellationRequested)
        { cancellation.ThrowIfCancellationRequested(); }
        finally { process.StandardInput.Close(); }
        await process.WaitForExitAsync(cancellation);
        if (process.ExitCode != 0)
            throw new InvalidOperationException("Tesseract could not read this view. Check that English data is installed. " + (await errors).Trim());
        return await transcript;
    }
}
