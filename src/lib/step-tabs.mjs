// Wires up the tab groups made by rehype-step-carousel.mjs: a click or the arrow, Home and End keys on the tabs
// show one panel and hide the others, and a link to something inside a hidden panel, such as an entry of "On this
// page", opens that panel first. Until this runs the tabs stay hidden and every panel shows.

export function tabKeyTarget(key, current, count) {
  const targets = { ArrowLeft: (current - 1 + count) % count, ArrowRight: (current + 1) % count, Home: 0, End: count - 1 };
  return key in targets ? targets[key] : null;
}

function enhance(group) {
  const list = group.querySelector('[role="tablist"]');
  const tabs = list ? [...list.querySelectorAll('[role="tab"]')] : [];
  const panels = tabs.map((tab) => group.querySelector(`#${CSS.escape(tab.getAttribute('aria-controls') ?? '')}`));
  if (tabs.length === 0 || panels.some((panel) => !panel)) return null;
  group.dataset.enhanced = '';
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
  const openTarget = () => {
    const id = decodeURIComponent(location.hash.slice(1));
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
  openTarget();
  root.defaultView?.addEventListener('hashchange', openTarget);
}
