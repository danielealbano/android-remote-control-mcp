// Opens the demo clips of the home page in a dialog, a carousel of the full clips that starts from the one that was
// clicked, while a click with a modifier key or another button still follows the link to the clip itself, as every
// click does without JavaScript. Escape, the close button and a click on the backdrop close the dialog, and the focus
// goes back to the clip it was opened from.

export function opensLightbox(event) {
  return event.button === 0 && !event.metaKey && !event.ctrlKey && !event.shiftKey && !event.altKey && !event.defaultPrevented;
}

export function enhanceDemoClips(root) {
  const clips = root.querySelector('[data-demo-clips]');
  const dialog = root.querySelector('[data-demo-lightbox]');
  const carousel = dialog?.querySelector('[data-step-carousel]');
  const track = carousel?.querySelector('.step-carousel-track');
  const close = dialog?.querySelector('[data-demo-lightbox-close]');
  if (!clips || !track || !close || typeof dialog.showModal !== 'function') return;
  let opener = null;

  clips.addEventListener('click', (event) => {
    const link = event.target instanceof Element ? event.target.closest('a[data-demo-index]') : null;
    if (!link || !opensLightbox(event)) return;
    event.preventDefault();
    opener = link;
    dialog.showModal();
    carousel.dispatchEvent(new CustomEvent('step-carousel-show', { detail: { index: Number(link.dataset.demoIndex) } }));
    // The track takes the arrow keys, so the demos can be browsed as soon as the dialog opens.
    track.focus();
  });
  close.addEventListener('click', () => dialog.close());
  // The content fills the dialog, so a click whose target is the dialog itself landed on its backdrop.
  dialog.addEventListener('click', (event) => {
    if (event.target === dialog) dialog.close();
  });
  dialog.addEventListener('close', () => {
    opener?.focus();
    opener = null;
  });
}
