let items = [];
try { items = JSON.parse(blank.storage.get('items')) || []; } catch (e) {}

blank.widget({
  name: 'Tareas',
  render: () => {
    const done = items.filter((item) => item.done).length;
    const parts = [];
    if (items.length === 0) parts.push(blank.ui.empty('Nada pendiente', { detail: 'Escribe tu primera tarea.' }));
    else parts.push(blank.ui.progress(done + ' de ' + items.length + ' hechas', done / items.length * 100), blank.ui.checklist('done', items));
    parts.push(blank.ui.input('Nueva tarea', 'add'));
    if (done > 0) parts.push(blank.ui.button('Quitar las hechas', 'clear'));
    return { components: parts };
  },
  onEvent: (id, value) => {
    let next = items;
    if (id === 'add' && String(value).trim()) next = items.concat({ id: String(Date.now()), text: String(value).trim().slice(0, 120), done: false });
    if (id === 'done') next = items.map((item) => item.id === value.id ? Object.assign({}, item, { done: value.value }) : item);
    if (id === 'clear') next = items.filter((item) => !item.done);
    if (next.length > 30 || !blank.storage.set('items', JSON.stringify(next))) throw new Error('La lista está llena. Quita alguna tarea.');
    items = next;
  }
});
