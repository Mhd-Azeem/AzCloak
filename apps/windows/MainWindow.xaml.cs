using Microsoft.Win32;
using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;

namespace AzCloak;

public partial class MainWindow : Window
{
    [UnmanagedFunctionPointer(CallingConvention.Cdecl)]
    private delegate int Checkpoint(int iteration, int limit);

    [DllImport("azcloak_native", CallingConvention = CallingConvention.Cdecl)]
    private static extern int process([In, Out] byte[] rgba, int width, int height, int mode,
        Checkpoint callback, [Out] double[] metrics);

    private readonly string historyFile = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
        "AZ Cloak", "exports.txt");
    private string[] paths = [];
    private BitmapSource? original;
    private BitmapSource? output;
    private CancellationTokenSource? cancellation;
    private int progressValue;

    public MainWindow()
    {
        InitializeComponent();
        try
        {
            if (File.Exists(historyFile))
                foreach (string item in File.ReadLines(historyFile).Take(50)) History.Items.Add(item);
        }
        catch (IOException) { Status.Text = "Could not read local history."; }
        catch (UnauthorizedAccessException) { Status.Text = "Could not read local history."; }
        RunButton.IsEnabled = false;
    }

    private void Open(object sender, RoutedEventArgs e)
    {
        var dialog = new OpenFileDialog
        {
            Filter = "Images|*.png;*.jpg;*.jpeg;*.webp",
            Multiselect = true
        };
        if (dialog.ShowDialog(this) == true) Select(dialog.FileNames);
    }

    private void FilesDropped(object sender, DragEventArgs e)
    {
        if (cancellation is null && e.Data.GetData(DataFormats.FileDrop) is string[] files)
            Select(files);
    }

    private void Select(string[] files)
    {
        paths = files;
        original = output = null;
        Preview.Source = null;
        Status.Text = $"{paths.Length} image(s) selected";
        RunButton.IsEnabled = paths.Length > 0;
    }

    private void UpdatePreview(object sender, RoutedEventArgs e)
    {
        if (Preview is not null) Preview.Source = ShowOriginal.IsChecked == true ? original : output ?? original;
    }

    private void Cancel(object sender, RoutedEventArgs e) => cancellation?.Cancel();

    private async void Run(object sender, RoutedEventArgs e)
    {
        var folder = new OpenFolderDialog { Title = "Select a folder for PNG exports" };
        if (folder.ShowDialog(this) != true) return;
        using var source = new CancellationTokenSource();
        cancellation = source;
        OpenButton.IsEnabled = RunButton.IsEnabled = false;
        CancelButton.IsEnabled = true;
        int mode = Modes.SelectedIndex;
        int saved = 0;
        int skipped = 0;
        var clock = Stopwatch.StartNew();
        var timer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(250) };
        int current = 0;
        timer.Tick += (_, _) =>
        {
            Progress.Value = Volatile.Read(ref progressValue);
            Status.Text = $"Processing {current} of {paths.Length} · {clock.Elapsed.TotalSeconds:F0} s elapsed";
        };
        timer.Start();
        var failures = new List<string>();
        string lastQuality = "";
        try
        {
            foreach (var path in paths)
            {
                if (source.IsCancellationRequested) break;
                current++;
                Volatile.Write(ref progressValue, 0);
                try
                {
                    var result = await Task.Run(() => ProcessOne(path, folder.FolderName, mode, source.Token));
                    original = result.Original;
                    output = result.Output;
                    UpdatePreview(this, e);
                    if (result.Saved is not null)
                    {
                        saved++;
                        History.Items.Insert(0, result.Saved);
                        while (History.Items.Count > 50) History.Items.RemoveAt(50);
                        lastQuality = $" · SSIM {result.Ssim:F5} · PSNR {result.Psnr:F2} dB";
                    }
                    else skipped++;
                }
                catch (Exception failure)
                {
                    failures.Add($"{Path.GetFileName(path)}: {failure.Message}");
                }
            }
            try { PersistHistory(); }
            catch (IOException) { failures.Add("Could not write local history."); }
            catch (UnauthorizedAccessException) { failures.Add("Could not write local history."); }
        }
        finally
        {
            timer.Stop();
            cancellation = null;
            OpenButton.IsEnabled = RunButton.IsEnabled = true;
            CancelButton.IsEnabled = false;
            Progress.Value = 0;
            string outcome = source.IsCancellationRequested ? "Cancelled" : "Finished";
            Status.Text = $"{outcome} · {saved} saved · {skipped} without a saved candidate · {failures.Count} errors{lastQuality}";
            if (failures.Count > 0) Status.Text += "\n" + failures[0];
        }
    }

    private sealed record Export(BitmapSource Original, BitmapSource? Output, string? Saved, double Ssim, double Psnr);

    private Export ProcessOne(string path, string folder, int mode, CancellationToken token)
    {
        using var file = File.OpenRead(path);
        var decoder = BitmapDecoder.Create(file, BitmapCreateOptions.PreservePixelFormat,
            BitmapCacheOption.OnDemand);
        BitmapSource frame = ApplyOrientation(decoder.Frames[0]);
        int width = frame.PixelWidth, height = frame.PixelHeight;
        if ((long)width * height > 16_000_000)
            throw new InvalidDataException("Images up to 16 megapixels are supported on Windows.");
        var input = new FormatConvertedBitmap(frame, PixelFormats.Bgra32, null, 0);
        var bytes = new byte[width * height * 4];
        input.CopyPixels(bytes, width * 4, 0);
        SwapRedAndBlue(bytes);
        var before = PreviewBitmap(bytes, width, height);
        var metrics = new double[3];
        int result = process(bytes, width, height, mode, (iteration, limit) =>
        {
            Volatile.Write(ref progressValue, 100 * iteration / limit);
            return token.IsCancellationRequested ? 0 : 1;
        }, metrics);
        if (result == -2) throw new OutOfMemoryException("Select a smaller image.");
        if (result < 0) throw new InvalidOperationException("Native processing failed.");
        if (metrics[2] <= 0) return new Export(before, null, null, metrics[0], metrics[1]);
        var after = MakeBitmap(bytes, width, height);
        var preview = Shrink(after);
        if (token.IsCancellationRequested) return new Export(before, preview, null, metrics[0], metrics[1]);
        var encoder = new PngBitmapEncoder();
        encoder.Frames.Add(BitmapFrame.Create(after));
        string export = Path.Combine(folder, $"{Path.GetFileNameWithoutExtension(path)}-azcloak-{Guid.NewGuid():N}.png");
        try
        {
            using (var stream = new FileStream(export, FileMode.CreateNew))
                encoder.Save(stream);
            VerifyPng(export, after);
        }
        catch
        {
            if (File.Exists(export)) File.Delete(export);
            throw;
        }
        return new Export(before, preview, Path.GetFileName(export), metrics[0], metrics[1]);
    }

    private static void VerifyPng(string path, BitmapSource expected)
    {
        using var file = File.OpenRead(path);
        var decoder = new PngBitmapDecoder(file, BitmapCreateOptions.PreservePixelFormat,
            BitmapCacheOption.OnDemand);
        var decoded = new FormatConvertedBitmap(decoder.Frames[0], PixelFormats.Bgra32, null, 0);
        if (decoded.PixelWidth != expected.PixelWidth || decoded.PixelHeight != expected.PixelHeight)
            throw new InvalidDataException("PNG verification failed: dimensions changed.");
        int stride = expected.PixelWidth * 4;
        var actualRow = new byte[stride];
        var expectedRow = new byte[stride];
        for (int row = 0; row < decoded.PixelHeight; row++)
        {
            var bounds = new Int32Rect(0, row, decoded.PixelWidth, 1);
            expected.CopyPixels(bounds, expectedRow, stride, 0);
            decoded.CopyPixels(bounds, actualRow, stride, 0);
            if (!actualRow.AsSpan().SequenceEqual(expectedRow))
                throw new InvalidDataException("PNG verification failed: decoded pixels changed.");
        }
    }

    private static BitmapSource ApplyOrientation(BitmapFrame frame)
    {
        ushort orientation = 1;
        if (frame.Metadata is BitmapMetadata metadata)
        {
            try
            {
                if (metadata.GetQuery("/app1/ifd/{ushort=274}") is ushort value)
                    orientation = value;
            }
            catch (NotSupportedException) { }
        }
        var transform = orientation switch
        {
            2 => new Matrix(-1, 0, 0, 1, 0, 0),
            3 => new Matrix(-1, 0, 0, -1, 0, 0),
            4 => new Matrix(1, 0, 0, -1, 0, 0),
            5 => new Matrix(0, 1, 1, 0, 0, 0),
            6 => new Matrix(0, 1, -1, 0, 0, 0),
            7 => new Matrix(0, -1, -1, 0, 0, 0),
            8 => new Matrix(0, -1, 1, 0, 0, 0),
            _ => Matrix.Identity
        };
        return transform.IsIdentity ? frame : new TransformedBitmap(frame, new MatrixTransform(transform));
    }

    private static void SwapRedAndBlue(byte[] pixels)
    {
        for (int i = 0; i < pixels.Length; i += 4)
            (pixels[i], pixels[i + 2]) = (pixels[i + 2], pixels[i]);
    }

    private static BitmapSource MakeBitmap(byte[] rgba, int width, int height)
    {
        var bgra = (byte[])rgba.Clone();
        SwapRedAndBlue(bgra);
        return BitmapSource.Create(width, height, 96, 96, PixelFormats.Bgra32, null, bgra, width * 4);
    }

    private static BitmapSource PreviewBitmap(byte[] rgba, int width, int height) =>
        Shrink(MakeBitmap(rgba, width, height));

    private static BitmapSource Shrink(BitmapSource bitmap)
    {
        double scale = Math.Min(1, 1200.0 / Math.Max(bitmap.PixelWidth, bitmap.PixelHeight));
        var preview = new TransformedBitmap(bitmap, new ScaleTransform(scale, scale));
        preview.Freeze();
        return preview;
    }

    private void PersistHistory()
    {
        Directory.CreateDirectory(Path.GetDirectoryName(historyFile)!);
        File.WriteAllLines(historyFile, History.Items.Cast<string>());
    }

    private void ClearHistory(object sender, RoutedEventArgs e)
    {
        try
        {
            File.Delete(historyFile);
            History.Items.Clear();
        }
        catch (IOException) { Status.Text = "Could not clear local history."; }
        catch (UnauthorizedAccessException) { Status.Text = "Could not clear local history."; }
    }
}
