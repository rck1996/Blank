blank.widget({
  name: 'Notas',
  render: () => ({ components: [blank.ui.note(blank.storage.get('text'), 'text', { placeholder: 'Escribe lo que no quieras olvidar' })] }),
  onEvent: (id, value) => {
    if (!blank.storage.set('text', value)) throw new Error('La nota es demasiado larga y no se guardó.');
  }
});
