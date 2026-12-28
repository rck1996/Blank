const accounts = ['Primera', 'Segunda', 'Tercera'];
const mailbox = 'https://mail.google.com/mail/u/' + Math.max(0, accounts.indexOf(blank.settings.account)) + '/';

blank.widget({
  name: 'Gmail',
  interval: 300,
  settings: [{ id: 'account', label: 'Cuenta, por orden de inicio de sesión', type: 'choice', value: 'Primera', options: accounts }],
  render: async () => {
    const open = (title) => blank.ui.list([{ icon: 'mail', title, url: mailbox }]);
    let text;
    try { text = await blank.fetch(mailbox + 'feed/atom', { text: true }); } catch (error) {
      // Google answers with a redirect or a 401 when nobody has signed in.
      if (!/^HTTP (30\d|401|403)$/.test(error.message)) throw error;
      return { components: [blank.ui.empty('Inicia sesión en Gmail', { detail: 'Ábrelo en blank. y vuelve aquí. El widget usa esa sesión y nunca ve tu contraseña.' }), open('Abrir Gmail')] };
    }
    const document = new DOMParser().parseFromString(text, 'text/xml');
    if (!document.querySelector('feed')) throw new Error('Gmail no envió la lista de correos');
    const child = (node, name) => { const found = Array.from(node.children).find((c) => c.localName === name); return found ? found.textContent.trim() : ''; };
    const entries = Array.from(document.getElementsByTagName('entry'));
    const count = Number(child(document.documentElement, 'fullcount')) || entries.length;
    if (blank.size === 'small') return { components: [blank.ui.value(count, { caption: 'sin leer' }), open('Abrir')] };
    if (!count) return { components: [blank.ui.empty('Todo leído', { detail: 'No tienes correos sin leer en Recibidos.' }), open('Abrir Gmail')] };
    const items = entries.slice(0, blank.size === 'large' ? 8 : 3).map((entry) => {
      const author = Array.from(entry.children).find((c) => c.localName === 'author');
      const link = Array.from(entry.children).find((c) => c.localName === 'link');
      const url = link ? (link.getAttribute('href') || '').replace(/^http:/, 'https:') : '';
      return {
        title: child(entry, 'title') || '(sin asunto)',
        detail: blank.ago(child(entry, 'issued') || child(entry, 'modified')) + (author ? ' · ' + (child(author, 'name') || child(author, 'email')) : ''),
        url: url.startsWith('https://mail.google.com/') ? url : mailbox
      };
    });
    return { components: [blank.ui.caption(count === 1 ? '1 sin leer' : count + ' sin leer'), blank.ui.list(items)] };
  }
});
