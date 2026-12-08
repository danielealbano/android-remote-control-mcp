// Wires up the tab groups made by rehype-step-carousel.mjs: a click or the arrow, Home and End keys on the tabs
// show one panel and hide the others, and a link to something inside a hidden panel, such as an entry of "On this
// page", opens that panel first, also when the same link is followed again. Until this runs the tabs stay hidden and
// every panel shows.

export function tabKeyTarget(key, current, count) {
  const targets = { ArrowLeft: (current - 1 + count) % count, ArrowRight: (current + 1) % count, Home: 0, End: count - 1 };
  return key in targets ? targets[key] : null;
}

// The id a hash names, or null for an empty or malformed one.
export function hashTarget(hash) {
  if (!hash || hash === '#') return null;
  try {
    return decodeURIComponent(hash.slice(1));
  } catch {
    return null;
  }
}

function enhance(group) {
  const list = group.querySelector('[role="tablist"]');
  const tabs = list ? [...list.querySelectorAll('[role="tab"]')] : [];
  const panels = tabs.map((tab) => group.querySelector(`#${CSS.escape(tab.getAttribute('aria-controls') ?? '')}`));
  if (tabs.length === 0 || panels.some((panel) => !panel)) return null;
  group.dataset.enhanced = '';
  // The heading of each panel only repeats its tab and is hidden, so its anchor link leaves the focus order.
  for (const panel of panels) {
    for (const link of panel.firstElementChild?.querySelectorAll('a[href]') ?? []) link.setAttribute('tabindex', '-1');
  }
  const select = (index, focus) => {
    tabs.forEach((tab, tabIndex) => {
      const selected = tabIndex === index;
      tab.setAttribute('aria-selected', String(selected));
      tab.tabIndex = selected ? 0 : -1;
      panels[tabIndex].hidden = !selected;
    });
    if (focus) tabs[index].focus();
  };
  tabs.forEach((tab, index) => tab.addEventListener('click', () => select(index, false)));
  list.addEventListener('keydown', (event) => {
    const current = tabs.indexOf(event.target);
    const target = current < 0 ? null : tabKeyTarget(event.key, current, tabs.length);
    if (target === null) return;
    event.preventDefault();
    select(target, true);
  });
  select(0, false);
  list.hidden = false;
  return { panels, select };
}

export function enhanceStepTabs(root, location) {
  const groups = [...root.querySelectorAll('[data-step-tabs]:not([data-enhanced])')].map(enhance).filter(Boolean);
  const openTarget = (hash) => {
    const id = hashTarget(hash);
    const target = id ? root.getElementById(id) : null;
    if (!target) return;
    for (const { panels, select } of groups) {
      const index = panels.findIndex((panel) => panel.contains(target));
      if (index >= 0 && panels[index].hidden) {
        select(index, false);
        target.scrollIntoView();
      }
    }
  };
  openTarget(location.hash);
  root.defaultView?.addEventListener('hashchange', () => openTarget(location.hash));
  // Following a link to the hash the address already has fires no hashchange, so links are watched too.
  root.addEventListener('click', (event) => {
    const link = event.target instanceof Element ? event.target.closest('a[href*="#"]') : null;
    if (!link) return;
    const url = new URL(link.href, location.href);
    if (url.origin === location.origin && url.pathname === location.pathname) queueMicrotask(() => openTarget(url.hash));
  });
}
