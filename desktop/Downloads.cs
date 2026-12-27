using Microsoft.Web.WebView2.Core;
using System.IO;
using System.Text.Json;

namespace Blank.Desktop;

internal enum DownloadState { Active, Completed, Stopped }

internal sealed record SavedDownload(string File, string Source, DateTimeOffset Date, long Size, bool Completed);

/// <summary>One file, while it arrives and afterwards in the list.</summary>
internal sealed class Download(string file, string source, DateTimeOffset date)
{
    private long lastBytes;
    private DateTime lastTime = DateTime.UtcNow;

    internal string File => file;
    internal string Source => source;
    internal DateTimeOffset Date => date;
    internal string Name => Path.GetFileName(file);
    internal CoreWebView2DownloadOperation? Operation;
    internal DownloadState State;
    internal long Received;
    /// <summary>Zero when the site does not say how big the file is.</summary>
    internal long Total;
    internal double Speed;

    /// <summary>Reads how far it is. Called a few times a second, which is less work than following every change.</summary>
    internal void Measure()
    {
        if (Operation is null || State != DownloadState.Active) return;
        Received = Operation.BytesReceived;
        Total = (long)(Operation.TotalBytesToReceive ?? 0);
        double seconds = (DateTime.UtcNow - lastTime).TotalSeconds;
        if (seconds < 0.8) return;
        Speed = (Received - lastBytes) / seconds;
        lastBytes = Received;
        lastTime = DateTime.UtcNow;
    }

    internal string Detail => State switch
    {
        DownloadState.Active when Total > 0 => $"{Size(Received)} de {Size(Total)}" + (Speed > 0 ? $" · {Size((long)Speed)}/s" : ""),
        DownloadState.Active => Size(Received),
        DownloadState.Completed => $"{Size(Received)} · {date.LocalDateTime:d MMM}",
        _ => "No se completó"
    };

    private static string Size(long bytes) => bytes switch
    {
        >= 1L << 30 => $"{bytes / (double)(1L << 30):0.0} GB",
        >= 1L << 20 => $"{bytes / (double)(1L << 20):0.0} MB",
        >= 1L << 10 => $"{bytes / (double)(1L << 10):0} KB",
        _ => $"{bytes} B"
    };
}

/// <summary>The latest downloads, newest first. A private window keeps its own, only in memory.</summary>
internal sealed class DownloadList(string? path)
{
    private const int Limit = 60;
    private readonly List<Download> items = [];

    internal IReadOnlyList<Download> Items => items;
    internal IEnumerable<Download> Active => items.Where(item => item.State == DownloadState.Active);

    internal void Load()
    {
        if (path is null || !File.Exists(path)) return;
        try
        {
            foreach (var saved in JsonSerializer.Deserialize(File.ReadAllText(path), ProfileJson.Default.ListSavedDownload) ?? [])
                if (saved is { File.Length: > 0 })
                    items.Add(new Download(saved.File, saved.Source ?? "", saved.Date)
                        { State = saved.Completed ? DownloadState.Completed : DownloadState.Stopped, Received = saved.Size });
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or JsonException)
        {
            // Only the list is lost. The files are where they were saved.
        }
    }

    internal void Add(Download download)
    {
        items.Insert(0, download);
        for (int index = items.Count - 1; index >= Limit; index--)
            if (items[index].State != DownloadState.Active) items.RemoveAt(index);
    }

    internal void Remove(Download download)
    {
        items.Remove(download);
        Save();
    }

    internal void Save()
    {
        if (path is null) return;
        var saved = items.Select(item => new SavedDownload(item.File, item.Source, item.Date, item.Received, item.State == DownloadState.Completed)).ToList();
        try { ProfileFiles.SaveText(path, JsonSerializer.Serialize(saved, ProfileJson.Default.ListSavedDownload)); }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { }
    }
}
