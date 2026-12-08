// Wires up the carousels made by rehype-step-carousel.mjs: the previous and next buttons, the dots and the arrow,
// Home and End keys move the track one step at a time, while swiping is the native sideways scroll of the track.
// The buttons, the dots and which step's links can take the focus follow the track at once, while the counter,
// which screen readers announce, changes only once the track stops, so a jump of several steps is announced once.
// A resize, which changes the width of every step, keeps the step that was shown.

export const SETTLE_MS = 150;
const FOCUSABLE = 'a[href], button, input, select, textarea, [tabindex]';

export function stepIndex(scrollLeft, width, count) {
  if (!(width > 0) || count < 1) return 0;
  return Math.min(count - 1, Math.max(0, Math.round(scrollLeft / width)));
}

export function stepLabel(index, count) {
  return `Step ${index + 1} of ${count}`;
}

export function keyTarget(key, current, count) {
  const targets = { ArrowLeft: current - 1, ArrowRight: current + 1, Home: 0, End: count - 1 };
  return key in targets ? Math.min(count - 1, Math.max(0, targets[key])) : null;
}

function enhance(carousel, prefersReducedMotion) {
  const track = carousel.querySelector('.step-carousel-track');
  const controls = carousel.querySelector('.step-carousel-controls');
  const previous = carousel.querySelector('.step-carousel-prev');
  const next = carousel.querySelector('.step-carousel-next');
  const counter = carousel.querySelector('.step-carousel-counter');
  const dots = [...carousel.querySelectorAll('.step-carousel-dot')];
  const slides = track ? [...track.children] : [];
  const count = slides.length;
  if (!track || !controls || !previous || !next || !counter || count === 0) return;
  carousel.dataset.enhanced = '';

  // Every slide's own focus order, so the links of the steps that are out of view can be left out of it.
  const focusables = slides.map((slide) => [...slide.querySelectorAll(FOCUSABLE)].map((element) => [element, element.getAttribute('tabindex')]));
  let current = -1;
  let pending = null;
  let width = track.clientWidth;
  let settleTimer = 0;

  const show = (index) => {
    if (index === current) return;
    current = index;
    previous.setAttribute('aria-disabled', String(index === 0));
    next.setAttribute('aria-disabled', String(index === count - 1));
    dots.forEach((dot, dotIndex) => {
      if (dotIndex === index) dot.setAttribute('aria-current', 'step');
      else dot.removeAttribute('aria-current');
    });
    focusables.forEach((elements, slideIndex) => {
      for (const [element, original] of elements) {
        if (slideIndex === index) {
          if (original === null) element.removeAttribute('tabindex');
          else element.setAttribute('tabindex', original);
        } else {
          element.setAttribute('tabindex', '-1');
        }
      }
    });
  };
  const settle = () => {
    clearTimeout(settleTimer);
    settleTimer = setTimeout(() => {
      pending = null;
      // Writing the same text again would announce it again, for example when a hidden tab is shown.
      const label = stepLabel(current, count);
      if (counter.textContent !== label) counter.textContent = label;
    }, SETTLE_MS);
  };
  const goTo = (index) => {
    const target = Math.min(count - 1, Math.max(0, index));
    pending = target;
    track.scrollTo({ left: target * track.clientWidth, behavior: prefersReducedMotion ? 'auto' : 'smooth' });
    settle();
  };
  const step = (delta) => goTo((pending ?? current) + delta);

  previous.addEventListener('click', () => {
    if (previous.getAttribute('aria-disabled') !== 'true') step(-1);
  });
  next.addEventListener('click', () => {
    if (next.getAttribute('aria-disabled') !== 'true') step(1);
  });
  dots.forEach((dot, index) => dot.addEventListener('click', () => goTo(index)));
  track.addEventListener('keydown', (event) => {
    const target = keyTarget(event.key, pending ?? current, count);
    if (target === null) return;
    event.preventDefault();
    goTo(target);
  });
  let frame = 0;
  track.addEventListener(
    'scroll',
    () => {
      cancelAnimationFrame(frame);
      frame = requestAnimationFrame(() => {
        // A scroll caused by a resize is put right by the observer below, which knows the step that was shown.
        if (track.clientWidth !== width) return;
        show(stepIndex(track.scrollLeft, track.clientWidth, count));
        settle();
      });
    },
    { passive: true },
  );
  new ResizeObserver(() => {
    if (track.clientWidth === width) return;
    width = track.clientWidth;
    track.scrollTo({ left: (pending ?? current) * width, behavior: 'auto' });
  }).observe(track);

  show(stepIndex(track.scrollLeft, track.clientWidth, count));
  counter.textContent = stepLabel(current, count);
  controls.hidden = false;
}

export function enhanceStepCarousels(root, prefersReducedMotion = false) {
  for (const carousel of root.querySelectorAll('[data-step-carousel]:not([data-enhanced])')) {
    enhance(carousel, prefersReducedMotion);
  }
}
