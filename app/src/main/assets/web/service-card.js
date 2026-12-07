/* A card only reads its own provider. The existing bridge owns authentication and caching. */
window.CampusServiceCard = function (options) {
  const card = document.createElement('section');
  card.className = 'card service-card';
  card.innerHTML = '<header><h2></h2><button class="mini-btn refresh">刷新</button></header>' +
    '<p class="service-value"></p><p class="service-meta"></p>' +
    '<p class="service-mask">数值已隐藏</p><footer></footer>';
  card.querySelector('h2').textContent = options.title;
  const refresh = card.querySelector('.refresh');
  refresh.setAttribute('aria-label', '刷新' + options.title);
  const value = card.querySelector('.service-value');
  const meta = card.querySelector('.service-meta');
  meta.setAttribute('role', 'status');
  const footer = card.querySelector('footer');
  const action = document.createElement('button');
  footer.appendChild(action);
  function setAction(label, handler) {
    action.textContent = label;
    action.onclick = handler;
  }
  if (options.shortcut) {
    const shortcut = document.createElement('button');
    shortcut.textContent = options.shortcut.label;
    shortcut.onclick = options.shortcut.open;
    footer.appendChild(shortcut);
  }
  let hasReading = false;
  let loading = false;
  function show(data) {
    const reading = options.format(data);
    value.textContent = reading.value;
    meta.textContent = reading.note;
    hasReading = !data.needRoom;
    card.classList.toggle('has-reading', hasReading);
    setAction(data.needRoom ? '选择寝室' : '查看明细', options.open);
  }
  async function load(force) {
    if (loading) return;
    loading = true;
    refresh.disabled = true;
    meta.textContent = '读取中…';
    try {
      const status = await options.status();
      if (!status.bound) {
        card.classList.remove('has-reading');
        value.textContent = '未绑定';
        hasReading = false;
        meta.textContent = '';
        setAction('绑定账号', options.bind);
        return;
      }
      if (!force && options.cached) {
        try {
          const cache = await options.cached();
          if (cache.json) {
            show(JSON.parse(cache.json));
            meta.textContent = ['上次结果', meta.textContent].filter(Boolean).join(' · ');
          }
        } catch { /* Older installations may have no usable cache. */ }
      }
      show(await options.read(force));
    } catch (error) {
      if (error.kind === 'auth' || !hasReading) {
        value.textContent = '—';
        hasReading = false;
        card.classList.remove('has-reading');
      }
      meta.textContent = (hasReading ? '上次结果 · ' : '') + (error.message || '读取失败');
      setAction(error.kind === 'auth' ? '重新登录' : '重试',
        error.kind === 'auth' ? options.bind : () => load(true));
    } finally {
      loading = false;
      refresh.disabled = false;
    }
  }
  action.hidden = true;
  load(false).finally(() => { action.hidden = false; });
  refresh.onclick = () => { if (!refresh.disabled) load(true); };
  return card;
};
