using System.Text.Json;

namespace Blank.Desktop;

internal sealed record LibraryEntry(string Title, string Url, DateTimeOffset Date)
{
    internal static LibraryEntry ForPage(Uri address, string title) =>
        new(string.IsNullOrWhiteSpace(title) ? address.IdnHost : title.Trim(), address.AbsoluteUri, DateTimeOffset.Now);
}

internal sealed record LibraryData(LibraryEntry[] Favorites, LibraryEntry[] History);

internal sealed class BrowserLibrary(string path)
{
    internal const int HistoryLimit = 250;
    private LibraryData data = new([], []);

    internal IReadOnlyList<LibraryEntry> Entries(bool history) => history ? data.History : data.Favorites;

    internal void Load()
    {
        if (!File.Exists(path)) return;
        var saved = JsonSerializer.Deserialize<LibraryData>(File.ReadAllText(path)) ?? new LibraryData([], []);
        data = new LibraryData(ValidEntries(saved.Favorites), ValidEntries(saved.History).Take(HistoryLimit).ToArray());
    }

    private static LibraryEntry[] ValidEntries(LibraryEntry[]? entries) =>
        (entries ?? []).Where(item => item is not null && item.Title is not null && item.Url is not null &&
            Address.TryWebUri(item.Url, out _)).DistinctBy(item => item.Url).ToArray();

    internal bool IsFavorite(Uri address) => data.Favorites.Any(item => item.Url == address.AbsoluteUri);

    internal void AddFavorite(LibraryEntry entry)
    {
        if (!data.Favorites.Any(item => item.Url == entry.Url))
            Save(data with { Favorites = [entry, .. data.Favorites] });
    }

    internal void Visit(LibraryEntry entry)
    {
        var previous = data.History.Where(item => item.Url != entry.Url).Take(HistoryLimit - 1);
        Save(data with { History = [entry, .. previous] });
    }

    internal void Remove(LibraryEntry entry, bool history)
    {
        var remaining = Entries(history).Where(item => item.Url != entry.Url).ToArray();
        Save(history ? data with { History = remaining } : data with { Favorites = remaining });
    }

    internal void ClearHistory() => Save(data with { History = [] });

    private void Save(LibraryData updated)
    {
        ProfileFiles.SaveJson(path, updated);
        data = updated;
    }
}
