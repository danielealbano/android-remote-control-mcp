// Wires up the carousels made by rehype-step-carousel.mjs: the previous and next buttons, the dots and the arrow,
// Home and End keys move the track one step at a time, while swiping is the native sideways scroll of the track, and
// the counter, the dots and the disabled buttons follow wherever the track ends up.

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
  const count = track?.children.length ?? 0;
  if (!track || !controls || !previous || !next || !counter || count === 0) return;
  carousel.dataset.enhanced = '';

  let current = -1;
  const show = (index) => {
    if (index === current) return;
    current = index;
    counter.textContent = stepLabel(index, count);
    previous.disabled = index === 0;
    next.disabled = index === count - 1;
    dots.forEach((dot, dotIndex) => {
      if (dotIndex === index) dot.setAttribute('aria-current', 'step');
      else dot.removeAttribute('aria-current');
    });
  };
  const goTo = (index) => {
    const target = Math.min(count - 1, Math.max(0, index));
    track.scrollTo({ left: target * track.clientWidth, behavior: prefersReducedMotion ? 'auto' : 'smooth' });
  };

  previous.addEventListener('click', () => goTo(current - 1));
  next.addEventListener('click', () => goTo(current + 1));
  dots.forEach((dot, index) => dot.addEventListener('click', () => goTo(index)));
  track.addEventListener('keydown', (event) => {
    const target = keyTarget(event.key, current, count);
    if (target === null) return;
    event.preventDefault();
    goTo(target);
  });
  let frame = 0;
  track.addEventListener(
    'scroll',
    () => {
      cancelAnimationFrame(frame);
      frame = requestAnimationFrame(() => show(stepIndex(track.scrollLeft, track.clientWidth, count)));
    },
    { passive: true },
  );
  show(stepIndex(track.scrollLeft, track.clientWidth, count));
  controls.hidden = false;
}

export function enhanceStepCarousels(root, prefersReducedMotion = false) {
  for (const carousel of root.querySelectorAll('[data-step-carousel]:not([data-enhanced])')) {
    enhance(carousel, prefersReducedMotion);
  }
}
