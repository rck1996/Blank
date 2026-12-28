using System.IO;
using System.Net;
using System.Net.Http;

namespace Blank.Desktop;

/// <summary>A list published as text: cached in the profile, and downloaded again every few days.</summary>
internal sealed class PublicList(string source, string cache, int days, Func<string, bool> select, int limit, Action<List<string>> use)
{
    private const int MaxSize = 5 * 1024 * 1024;
    // Fewer lines than this means that the download is not the list.
    private const int Least = 1000;
    private static readonly HttpClient Client = new(new HttpClientHandler { AllowAutoRedirect = false, AutomaticDecompression = DecompressionMethods.All })
        { Timeout = TimeSpan.FromSeconds(20) };

    internal DateTime? UpdatedAt { get; private set; }

    /// <summary>What is already on this computer first, so protection never waits for the network.</summary>
    internal async Task Refresh(bool allowDownload)
    {
        try
        {
            var file = new FileInfo(cache);
            if (file.Exists && file.Length is > 0 and <= MaxSize && Accept(await File.ReadAllTextAsync(cache).ConfigureAwait(false)) is not null)
            {
                UpdatedAt = file.LastWriteTimeUtc;
                var age = DateTime.UtcNow - file.LastWriteTimeUtc;
                if (age >= TimeSpan.Zero && age < TimeSpan.FromDays(days)) return;
            }
            if (!allowDownload) return;
            using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(20));
            using var response = await Client.GetAsync(source, HttpCompletionOption.ResponseHeadersRead, timeout.Token).ConfigureAwait(false);
            if (response.StatusCode != HttpStatusCode.OK) return;
            await using var body = await response.Content.ReadAsStreamAsync(timeout.Token).ConfigureAwait(false);
            using var bytes = new MemoryStream();
            var buffer = new byte[64 * 1024];
            int count;
            while ((count = await body.ReadAsync(buffer, timeout.Token).ConfigureAwait(false)) > 0)
            {
                if (bytes.Length + count > MaxSize) return;
                bytes.Write(buffer, 0, count);
            }
            if (Accept(System.Text.Encoding.UTF8.GetString(bytes.GetBuffer(), 0, (int)bytes.Length)) is not { } lines) return;
            UpdatedAt = DateTime.UtcNow;
            ProfileFiles.SaveText(cache, string.Join('\n', lines));
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or HttpRequestException or OperationCanceledException)
        {
            // The bundled rules and any earlier list stay in use.
        }
    }

    private List<string>? Accept(string text)
    {
        var lines = new List<string>();
        using var reader = new StringReader(text);
        while (lines.Count < limit && reader.ReadLine() is { } line)
            if (line.Trim() is { Length: > 0 } trimmed && select(trimmed)) lines.Add(trimmed);
        if (lines.Count < Least) return null;
        use(lines);
        return lines;
    }
}
