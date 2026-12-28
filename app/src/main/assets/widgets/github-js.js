blank.widget({
  name: 'GitHub Actions',
  interval: 60,
  render: async () => {
    const d = await blank.fetch('https://api.github.com/repos/rck1996/Blank/actions/runs?per_page=5');
    const ago = (t) => {
      const m = Math.max(0, Math.round((Date.now() - new Date(t)) / 60000));
      return m < 60 ? 'hace ' + m + ' min' : m < 1440 ? 'hace ' + Math.round(m / 60) + ' h' : 'hace ' + Math.round(m / 1440) + ' d';
    };
    return d.workflow_runs.map((r) => ({
      title: r.display_title || r.name,
      detail: '#' + r.run_number + ' · ' + ago(r.created_at) + ' · ' + r.head_branch,
      status: r.conclusion || r.status,
      url: r.html_url
    }));
  }
});
