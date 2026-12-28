using System.IO;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace Blank.Desktop;

/// <summary>
/// The widgets of blank.home, saved with the same names and shape as on Android (docs/widgets.md): "widgets_v2" by id,
/// "widgets_order", and one "ext:id:key" for each value that a widget stores. Fields that are not known here are kept.
/// </summary>
internal sealed class WidgetStore
{
    internal const int Limit = 8;
    private const int MaxKeys = 32, MaxKey = 100, MaxValue = 8192, MaxNote = 32_000;
    private readonly string path;
    private JsonObject data = [];
    /// <summary>The last results that must not reach the disk.</summary>
    private readonly Dictionary<string, JsonObject> unsaved = [];

    internal WidgetStore(string path) => this.path = path;

    /// <summary>The catalog of the app: id, name, size, network host and a preview of each widget.</summary>
    internal static IReadOnlyList<JsonObject> Catalog { get; } =
        ((JsonArray)JsonNode.Parse(Asset("catalog.json"))!["widgets"]!).OfType<JsonObject>().ToList();

    internal static string Asset(string name)
    {
        using var stream = typeof(WidgetStore).Assembly.GetManifestResourceStream("Blank.Widgets." + name);
        return stream is null ? "" : new StreamReader(stream).ReadToEnd();
    }

    internal static JsonObject? Listed(string id) => Catalog.FirstOrDefault(item => item.Text("id") == id);

    internal void Load()
    {
        if (File.Exists(path) && JsonNode.Parse(File.ReadAllText(path)) is JsonObject saved) data = saved;
    }

    private JsonObject Entries
    {
        get
        {
            if (data["widgets_v2"] is JsonObject entries) return entries;
            entries = [];
            data["widgets_v2"] = entries;
            return entries;
        }
    }

    internal List<string> Order
    {
        get
        {
            var saved = (data["widgets_order"] as JsonArray)?.Select(item => item?.ToString() ?? "") ?? [];
            return saved.Concat(Entries.Select(entry => entry.Key)).Distinct().Where(id => Entries[id] is JsonObject).ToList();
        }
    }

    internal JsonObject? this[string id] => Entries[id] as JsonObject;
    internal bool IsFull => Entries.Count >= Limit;

    internal string Source(string id) => Listed(id) is null ? this[id]?.Text("source") ?? "" : Asset(id + ".js");
    internal string Size(string id) => this[id]?.Text("size") is "small" or "medium" or "large" ? this[id]!.Text("size")
        : Listed(id)?.Text("size") is { Length: > 0 } size ? size : "medium";
    internal string Host(string id) => this[id]?.Flag("networkRevoked") == true ? ""
        : this[id]?.Text("host") is { } host && (host != WidgetNetwork.Mail || id == "gmail") ? host : "";
    internal bool IsMail(string id) => Host(id) == WidgetNetwork.Mail;
    /// <summary>The sites that the person wrote in the settings, the only ones that the "*" permission reaches.</summary>
    internal HashSet<string> Sites(string id) =>
        WidgetNetwork.Sites((this[id]?["settings"] as JsonObject)?.Select(setting => setting.Value?.ToString() ?? "") ?? []);
    internal int Interval(string id) => Math.Clamp((int)(this[id]?.Number("interval") ?? 0), 0, 3600);
    /// <summary>Seconds until the next draw. A result with a part missing can ask for an earlier one.</summary>
    internal int NextDraw(string id, JsonNode? result)
    {
        int interval = Interval(id), retry = (int)Math.Clamp((result as JsonObject)?.Number("retry") ?? 0, 0, 3600);
        return retry > 0 && interval > 0 ? Math.Min(Math.Max(retry, 30), interval) : interval;
    }

    internal void Add(JsonObject listed)
    {
        string id = listed.Text("id");
        var entry = new JsonObject { ["name"] = listed.Text("name"), ["interval"] = (int)listed.Number("interval") };
        if (listed.Text("host") is { Length: > 0 } host) entry["host"] = host;
        Entries[id] = entry;
        Move(id, Order.Count - 1);
    }

    internal void Change(string id, Action<JsonObject> change)
    {
        if (this[id] is not { } entry) return;
        change(entry);
        Save();
    }

    internal void Move(string id, int position)
    {
        var order = Order;
        if (!order.Remove(id)) return;
        order.Insert(Math.Clamp(position, 0, order.Count), id);
        data["widgets_order"] = new JsonArray([.. order.Select(item => (JsonNode)item)]);
        Save();
    }

    internal void Remove(string id)
    {
        var order = Order;
        order.Remove(id);
        Entries.Remove(id);
        data["widgets_order"] = new JsonArray([.. order.Select(item => (JsonNode)item)]);
        foreach (string key in Keys(id).ToList()) data.Remove(key);
        data.Remove("last:" + id);
        unsaved.Remove(id);
        Save();
    }

    // What the widget itself stores

    private IEnumerable<string> Keys(string id) => data.Select(item => item.Key).Where(key => key.StartsWith($"ext:{id}:", StringComparison.Ordinal));

    internal JsonObject Storage(string id)
    {
        var values = new JsonObject();
        foreach (string key in Keys(id)) values[key[$"ext:{id}:".Length..]] = data[key]?.ToString() ?? "";
        return values;
    }

    internal void Write(string id, string key, string value)
    {
        string name = $"ext:{id}:{key}";
        if (key.Length > MaxKey || value.Length > (id == "notes" && key == "text" ? MaxNote : MaxValue) || !data.ContainsKey(name) && Keys(id).Count() >= MaxKeys) return;
        data[name] = value;
        Save();
    }

    /// <summary>The last result of a widget that reads the network, shown at once the next time.</summary>
    internal JsonNode? Last(string id) => LastResult(id)?["value"];
    private JsonObject? LastResult(string id) => unsaved.GetValueOrDefault(id) ?? data["last:" + id] as JsonObject;
    internal DateTimeOffset? LastTime(string id) =>
        LastResult(id)?.Number("time") is > 0 and var time ? DateTimeOffset.FromUnixTimeSeconds((long)time) : null;

    internal void Remember(string id, JsonNode value)
    {
        var last = new JsonObject { ["time"] = DateTimeOffset.UtcNow.ToUnixTimeSeconds(), ["value"] = value.DeepClone() };
        if (IsMail(id))
        {
            unsaved[id] = last;
            return;
        }
        data["last:" + id] = last;
        Save();
    }

    /// <summary>Makes the next look at the home screen ask again. The result stays until there is a new one.</summary>
    internal void Expire(string id)
    {
        if (LastResult(id) is { } last) last["time"] = 0;
    }

    /// <summary>For when the sessions of the browser are closed.</summary>
    internal void ForgetMail() => unsaved.Clear();

    private void Save()
    {
        try { ProfileFiles.SaveText(path, data.ToJsonString()); }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            // It stays in memory, and the next change tries again.
        }
    }
}

/// <summary>Reads fields that a script wrote, which can be missing or of another type.</summary>
internal static class LooseJson
{
    internal static string Text(this JsonObject item, string name) => item[name] is JsonValue value ? value.ToString() : "";
    internal static bool Flag(this JsonObject item, string name) => item[name] is JsonValue value && value.GetValueKind() == JsonValueKind.True;
    internal static IEnumerable<JsonObject> Items(this JsonObject item, string name) => (item[name] as JsonArray)?.OfType<JsonObject>() ?? [];
    internal static double Number(this JsonObject item, string name) => Number(item[name]);
    internal static double Number(this JsonNode? node) =>
        node is JsonValue value && double.TryParse(value.ToString(), System.Globalization.CultureInfo.InvariantCulture, out double number) && double.IsFinite(number) ? number : 0;
}
