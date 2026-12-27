const repos = blank.lines('repos', 3).map((line) => line.replace(/^https?:\/\/(www\.)?github\.com\//, '').split('/').slice(0, 2).join('/').replace(/\.git$/, ''));

async function read(repo) {
  if (!/^[\w.-]+\/[\w.-]+$/.test(repo)) throw new Error('Escribe usuario/repositorio');
  const base = 'https://api.github.com/repos/' + repo;
  const [pulls, runs] = await Promise.all([blank.fetch(base + '/pulls?state=open&per_page=20'), blank.fetch(base + '/actions/runs?per_page=20')]);
  // Only the latest run of each branch says how it is now.
  const branches = new Set();
  const latest = runs.workflow_runs.filter((run) => !branches.has(run.head_branch + run.name) && branches.add(run.head_branch + run.name));
  return { repo, pulls, runs: latest };
}

blank.widget({
  name: 'GitHub',
  interval: 600,
  settings: [{ id: 'repos', label: 'Repositorios públicos, uno por línea', type: 'lines', placeholder: 'usuario/repositorio' }],
  render: async () => {
    if (!repos.length) return { components: [blank.ui.empty('Tus repositorios', { detail: 'Las pull requests abiertas y cómo va cada compilación.', settings: true })] };
    const results = await Promise.all(repos.map((repo) => read(repo).catch((error) => {
      const reason = error.message === 'HTTP 404' ? 'No existe o es privado' : error.message === 'HTTP 403' || error.message === 'HTTP 429' ? 'GitHub pide esperar un rato' : error.message;
      return { repo, error: new Error(repo + ': ' + reason) };
    })));
    const good = results.filter((r) => !r.error);
    if (!good.length) throw results[0].error;
    const many = repos.length > 1;
    const room = Math.max(1, Math.floor({ small: 2, medium: 4, large: 10 }[blank.size] / good.length));
    const items = good.flatMap(({ repo, pulls, runs }) => {
      const prefix = many ? repo.split('/')[1] + ' · ' : '';
      const shown = pulls.slice(0, Math.max(1, Math.ceil(room / 2))).map((pull) => ({
        icon: 'git-pull-request',
        title: pull.title,
        detail: prefix + '#' + pull.number + ' · ' + (pull.draft ? 'borrador · ' : '') + blank.ago(pull.updated_at),
        url: pull.html_url
      }));
      return shown.concat(runs.slice(0, room - shown.length).map((run) => ({
        status: run.conclusion || run.status,
        title: run.display_title || run.name,
        detail: prefix + run.head_branch + ' · ' + blank.ago(run.created_at),
        url: run.html_url
      })));
    });
    const open = good.reduce((total, r) => total + r.pulls.length, 0);
    const broken = good.reduce((total, r) => total + r.runs.filter((run) => run.conclusion === 'failure').length, 0);
    const summary = (many ? '' : repos[0] + ' · ') + (open === 1 ? '1 PR abierta' : (open > 19 ? 'Más de 19' : open || 'Ninguna') + (open ? ' PR abiertas' : ' PR abierta'));
    const components = [blank.ui.caption(summary + (broken ? ' · ' + (broken === 1 ? '1 rama falla' : broken + ' ramas fallan') : '')), blank.ui.list(items)];
    results.filter((r) => r.error).forEach((r) => components.push(blank.ui.caption(r.error.message)));
    return { components };
  }
});
