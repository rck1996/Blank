using Microsoft.Web.WebView2.Core;
using Microsoft.Win32;
using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Threading;

namespace Blank.Desktop;

/// <summary>Downloads: the button with its ring in the toolbar, the panel under it and the full list.</summary>
public partial class MainWindow
{
    private const int DownloadsInPanel = 5;
    private readonly DownloadList downloads;
    private readonly FlatButton downloadsButton;
    private readonly Ring downloadRing = new() { Width = 30, Height = 30 };
    private readonly DispatcherTimer progressTimer = new() { Interval = TimeSpan.FromMilliseconds(400) };
    /// <summary>Raised when the list changes, and with false when only the numbers of an active one did.</summary>
    private event Action<bool>? DownloadsChanged;

    private void StartDownload(Tab tab, CoreWebView2 core, CoreWebView2DownloadStartingEventArgs request)
    {
        // blank. shows the progress itself.
        request.Handled = true;
        // A link that opens a tab only to download would leave it empty.
        bool emptyTab = tabs.Count > 1 && !Address.TryWebUri(core.Source, out _);
        if (!settings.AskDownloads)
        {
            Follow(tab, request.ResultFilePath, request.DownloadOperation, emptyTab);
            return;
        }
        var deferral = request.GetDeferral();
        Dispatcher.BeginInvoke(() =>
        {
            try
            {
                var dialog = new SaveFileDialog { Title = "Guardar descarga", FileName = Path.GetFileName(request.ResultFilePath), OverwritePrompt = true, Filter = "Todos los archivos|*.*" };
                if (!IsLoaded || dialog.ShowDialog(this) != true)
                {
                    request.Cancel = true;
                    if (emptyTab) CloseEmpty(tab);
                    return;
                }
                request.ResultFilePath = dialog.FileName;
                Follow(tab, dialog.FileName, request.DownloadOperation, emptyTab);
            }
            finally { deferral.Complete(); }
        });
    }

    private void Follow(Tab tab, string file, CoreWebView2DownloadOperation operation, bool emptyTab)
    {
        var download = new Download(file, operation.Uri, DateTimeOffset.Now) { Operation = operation };
        downloads.Add(download);
        operation.StateChanged += (_, _) =>
        {
            download.Measure();
            download.State = operation.State switch
            {
                CoreWebView2DownloadState.Completed => DownloadState.Completed,
                CoreWebView2DownloadState.Interrupted => DownloadState.Stopped,
                _ => DownloadState.Active
            };
            if (download.State == DownloadState.Active) return;
            bool cancelled = operation.InterruptReason == CoreWebView2DownloadInterruptReason.UserCanceled;
            download.Operation = null;
            downloads.Save();
            ChangeDownloads();
            if (emptyTab) CloseEmpty(tab);
            if (popup?.IsOpen == true) return;
            if (download.State == DownloadState.Completed) Toast($"{Shortened(download.Name)} descargado", "Abrir carpeta", () => ShowInFolder(file));
            else if (!cancelled) Toast($"No se pudo descargar {Shortened(download.Name)}.");
        };
        if (emptyTab)
        {
            tab.Loading = false;
            tab.Title = download.Name;
            // The download may stop with its tab, so the tab waits behind the page that opened it.
            if (tab == current) Select(tabs[Math.Max(0, tabs.IndexOf(tab) - 1)]);
        }
        downloads.Save();
        ChangeDownloads();
    }

    private void CloseEmpty(Tab tab)
    {
        if (tab.Closed || tabs.Count < 2 || tab.Core is { } core && Address.TryWebUri(core.Source, out _)) return;
        tab.Address = null;
        CloseTab(tab);
    }

    private static string Shortened(string name) => name.Length <= 40 ? name : name[..24] + "…" + name[^14..];

    private void ChangeDownloads()
    {
        bool active = downloads.Active.Any();
        if (active) progressTimer.Start(); else progressTimer.Stop();
        downloadsButton.Visibility = downloads.Items.Any(item => item.Date > started) ? Visibility.Visible : Visibility.Collapsed;
        MeasureDownloads();
        DownloadsChanged?.Invoke(true);
    }

    private readonly DateTimeOffset started = DateTimeOffset.Now;

    private void MeasureDownloads()
    {
        long received = 0, total = 0;
        foreach (var item in downloads.Active)
        {
            item.Measure();
            received += item.Received;
            total += Math.Max(item.Total, item.Received);
        }
        downloadRing.Value = !downloads.Active.Any() ? -1 : total == 0 ? 0 : (double)received / total;
        DownloadsChanged?.Invoke(false);
    }

    private void ShowDownloadPanel()
    {
        var items = new StackPanel { Margin = new Thickness(6) };
        items.Children.Add(DownloadRows(DownloadsInPanel));
        items.Children.Add(Divider());
        items.Children.Add(privateBrowsing
            ? MenuItem("folder-open", "Abrir la carpeta Descargas", null, OpenDownloadsFolder)
            : MenuItem("download", "Ver todas", "Ctrl J", ShowDownloads));
        OpenPopup(downloadsButton, items, 360, alignRight: true);
    }

    private void ShowDownloads()
    {
        if (privateBrowsing) return;
        var rows = DownloadRows(int.MaxValue);
        rows.Margin = new Thickness(0, 22, 0, 0);
        var folder = Ui.Button("Abrir la carpeta Descargas", OpenDownloadsFolder);
        folder.HorizontalAlignment = HorizontalAlignment.Left;
        folder.Margin = new Thickness(0, 22, 0, 0);
        ShowScreen("Descargas", null, "Quitar un archivo de esta lista no lo borra del equipo", new StackPanel { Children = { rows, folder } });
    }

    /// <summary>The latest downloads, which keep up with the real ones while they are on screen.</summary>
    private StackPanel DownloadRows(int limit)
    {
        var rows = new StackPanel();
        var active = new List<Action>();
        void Fill()
        {
            rows.Children.Clear();
            active.Clear();
            foreach (var item in downloads.Items.Take(limit)) rows.Children.Add(DownloadRow(item, active));
            if (rows.Children.Count > 0) return;
            var empty = Ui.Text("Aún no has descargado nada.", 14, "Muted");
            empty.Margin = new Thickness(4, 12, 0, 12);
            rows.Children.Add(empty);
        }
        void Changed(bool list)
        {
            if (list) Fill();
            else foreach (var update in active) update();
        }
        rows.Loaded += (_, _) => { DownloadsChanged -= Changed; DownloadsChanged += Changed; };
        rows.Unloaded += (_, _) => DownloadsChanged -= Changed;
        Fill();
        return rows;
    }

    private FlatButton DownloadRow(Download item, List<Action> active)
    {
        bool running = item.State == DownloadState.Active;
        var lead = new Grid { Width = 28, Height = 28 };
        var ring = new Ring { Value = running ? 0 : -1 };
        lead.Children.Add(ring);
        lead.Children.Add(Ui.Icon(item.State == DownloadState.Completed ? "check" : "download", 14, item.State == DownloadState.Stopped ? "Muted" : "Ink"));
        var end = Ui.IconButton("x", running ? $"Cancelar {item.Name}" : $"Quitar {item.Name} de la lista", () =>
        {
            if (item.Operation is { } operation) operation.Cancel();
            else
            {
                downloads.Remove(item);
                ChangeDownloads();
            }
        }, 30, 14);
        // The row only shows the file. blank. never runs what was downloaded.
        var row = Ui.Row(lead, item.Name, item.Detail, end, () => { if (item.State == DownloadState.Completed) ShowInFolder(item.File); }, 54);
        row.Padding = new Thickness(10, 0, 6, 0);
        if (item.State == DownloadState.Completed) row.ToolTip = "Mostrar en la carpeta";
        if (!running) return row;
        var detail = ((StackPanel)((Grid)row.Content).Children[1]).Children.OfType<TextBlock>().Last();
        void Update()
        {
            detail.Text = item.Detail;
            ring.Value = item.Total > 0 ? (double)item.Received / item.Total : 0;
        }
        Update();
        active.Add(Update);
        return row;
    }

    private void OpenDownloadsFolder()
    {
        string folder = current.Core?.Profile.DefaultDownloadFolderPath is { Length: > 0 } chosen ? chosen
            : Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), "Downloads");
        try { Process.Start(new ProcessStartInfo(folder) { UseShellExecute = true }); }
        catch (System.ComponentModel.Win32Exception) { Toast("No se encontró la carpeta."); }
    }

    /// <summary>Opens the folder with the file selected. It never runs the file.</summary>
    private void ShowInFolder(string file)
    {
        if (!File.Exists(file))
        {
            Toast("El archivo ya no está ahí.");
            return;
        }
        try { Process.Start("explorer.exe", $"/select,\"{file}\""); }
        catch (System.ComponentModel.Win32Exception) { }
    }
}
