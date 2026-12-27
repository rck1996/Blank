using static Blank.Desktop.Chrome;

namespace Blank.Desktop;

internal sealed class LibraryWindow : Form
{
    private readonly BrowserLibrary library;
    private readonly TabControl sections = new() { Dock = DockStyle.Fill };
    private readonly TextBox filter = new() { Dock = DockStyle.Fill, PlaceholderText = "Filtrar por título o dirección", AccessibleName = "Filtrar biblioteca" };
    private readonly Label message = new() { Dock = DockStyle.Fill, TextAlign = ContentAlignment.MiddleLeft };
    private readonly ListView favorites = CreateList("Favoritos");
    private readonly ListView history = CreateList("Historial");
    private readonly Button open = new() { Text = "Abrir", AutoSize = true };
    private readonly Button remove = new() { Text = "Quitar", AutoSize = true };
    private readonly Button clear = new() { Text = "Borrar historial", AutoSize = true };

    internal Uri? Destination { get; private set; }
    private bool ShowingHistory => sections.SelectedIndex == 1;
    private ListView ActiveList => ShowingHistory ? history : favorites;
    private LibraryEntry? Selection => ActiveList.SelectedItems.Count == 0 ? null : (LibraryEntry?)ActiveList.SelectedItems[0].Tag;

    internal LibraryWindow(BrowserLibrary library, bool showHistory)
    {
        this.library = library;
        Text = "Biblioteca";
        ClientSize = new Size(700, 440);
        MinimumSize = new Size(520, 360);
        StartPosition = FormStartPosition.CenterParent;
        ShowInTaskbar = false;
        MinimizeBox = false;
        MaximizeBox = false;
        AutoScaleMode = AutoScaleMode.Dpi;
        Font = new Font("Segoe UI", 10);
        BackColor = Cream;
        ForeColor = Ink;

        sections.TabPages.Add(new TabPage("Favoritos") { Controls = { favorites } });
        sections.TabPages.Add(new TabPage("Historial") { Controls = { history } });
        sections.SelectedIndex = showHistory ? 1 : 0;
        var frame = new TableLayoutPanel { Dock = DockStyle.Fill, ColumnCount = 1, RowCount = 4, Padding = new Padding(16) };
        frame.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        frame.RowStyles.Add(new RowStyle(SizeType.Absolute, 42));
        frame.RowStyles.Add(new RowStyle(SizeType.Absolute, 26));
        frame.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        frame.RowStyles.Add(new RowStyle(SizeType.Absolute, 42));
        frame.Controls.Add(new AddressField(filter) { Dock = DockStyle.Fill, Margin = new Padding(0, 0, 0, 4) }, 0, 0);
        frame.Controls.Add(message, 0, 1);
        frame.Controls.Add(sections, 0, 2);
        message.ForeColor = Muted;

        var actions = new FlowLayoutPanel { Dock = DockStyle.Fill, FlowDirection = FlowDirection.RightToLeft, Padding = new Padding(0, 6, 0, 0) };
        var close = new Button { Text = "Cerrar", AutoSize = true, DialogResult = DialogResult.Cancel };
        actions.Controls.AddRange([close, open, remove, clear]);
        frame.Controls.Add(actions, 0, 3);
        Controls.Add(frame);
        CancelButton = close;
        AcceptButton = open;

        filter.TextChanged += (_, _) => RefreshEntries();
        sections.SelectedIndexChanged += (_, _) => RefreshEntries();
        foreach (var list in new[] { favorites, history })
        {
            list.SelectedIndexChanged += (_, _) => UpdateActions();
            list.ItemActivate += (_, _) => OpenSelection();
            list.ClientSizeChanged += (_, _) => SizeColumns(list);
        }
        open.Click += (_, _) => OpenSelection();
        remove.Click += (_, _) =>
        {
            if (Selection is { } entry) Change(() => library.Remove(entry, ShowingHistory));
        };
        clear.Click += (_, _) =>
        {
            if (MessageBox.Show(this, "¿Borrar las páginas registradas en el historial de Blank?", "Borrar historial",
                    MessageBoxButtons.YesNo, MessageBoxIcon.Question, MessageBoxDefaultButton.Button2) == DialogResult.Yes)
                Change(library.ClearHistory);
        };
        RefreshEntries();
    }

    private static ListView CreateList(string name)
    {
        var list = new ListView
        {
            Dock = DockStyle.Fill, View = View.Details, FullRowSelect = true, MultiSelect = false,
            HideSelection = false, AccessibleName = name, BackColor = Paper, ForeColor = Ink, BorderStyle = BorderStyle.None,
            HeaderStyle = ColumnHeaderStyle.Nonclickable
        };
        list.Columns.Add("Página", 230);
        list.Columns.Add("Sitio", 170);
        list.Columns.Add("Fecha", 105);
        return list;
    }

    private static void SizeColumns(ListView list)
    {
        var width = Math.Max(0, list.ClientSize.Width - SystemInformation.VerticalScrollBarWidth);
        list.Columns[0].Width = width * 55 / 100;
        list.Columns[1].Width = width * 25 / 100;
        list.Columns[2].Width = width - list.Columns[0].Width - list.Columns[1].Width;
    }

    private void RefreshEntries()
    {
        string query = filter.Text.Trim();
        var all = library.Entries(ShowingHistory);
        var list = ActiveList;
        list.BeginUpdate();
        try
        {
            list.Items.Clear();
            foreach (var entry in all.Where(entry => entry.Title.Contains(query, StringComparison.CurrentCultureIgnoreCase)
                || entry.Url.Contains(query, StringComparison.OrdinalIgnoreCase)))
            {
                var item = new ListViewItem(entry.Title) { Tag = entry };
                item.SubItems.Add(new Uri(entry.Url).IdnHost);
                item.SubItems.Add(entry.Date.ToLocalTime().ToString("d"));
                list.Items.Add(item);
            }
        }
        finally { list.EndUpdate(); }

        message.Text = list.Items.Count > 0 ? (list.Items.Count == 1 ? "1 página" : $"{list.Items.Count} páginas")
            : all.Count > 0 ? "No hay coincidencias."
            : ShowingHistory ? "El historial está vacío." : "Guarda una página con la estrella de la barra.";
        UpdateActions();
    }

    private void UpdateActions()
    {
        open.Enabled = remove.Enabled = Selection is not null;
        clear.Visible = ShowingHistory;
        clear.Enabled = history.Items.Count > 0 || library.Entries(history: true).Count > 0;
    }

    private void OpenSelection()
    {
        if (Selection is not { } entry || !Address.TryWebUri(entry.Url, out var target)) return;
        Destination = target;
        DialogResult = DialogResult.OK;
    }

    private void Change(Action change)
    {
        try { change(); }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            message.Text = "No se pudo guardar el cambio.";
            return;
        }
        RefreshEntries();
    }
}
