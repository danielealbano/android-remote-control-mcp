// Checks the built site in Chromium, with classic scrollbars: the header links and the mobile menu at the widths
// where their layout changes, with the widest star count, without cutting the site title, the star count read from
// GitHub, the screenshot carousels and the tabs of the pages that have them, and that the home page and those pages
// do not scroll sideways. It never depends on a page of the docs by name: it takes the first page of the sidebar, and
// finds the carousels and the tabs by looking for them. Run it after "npm run build" with "npm run test:site", which
// refuses a build of other sources than the current ones.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';
import { RECORD, sourcesHash } from '../scripts/sources-hash.mjs';

const ROOT = fileURLToPath(new URL('../', import.meta.url));
const DIST = path.join(ROOT, 'dist') + path.sep;
const TYPES = { '.html': 'text/html', '.css': 'text/css', '.js': 'text/javascript', '.svg': 'image/svg+xml', '.png': 'image/png', '.gif': 'image/gif', '.json': 'application/json' };
// The widest count formatStars gives is five characters, such as 99.9k.
const WIDEST_STARS = 99949;
const WIDEST_LABEL = '99.9k';

let server;
let browser;
let base;

function serve(request, response) {
  let urlPath;
  try {
    urlPath = decodeURIComponent(new URL(request.url, 'http://site').pathname);
  } catch {
    response.writeHead(400).end();
    return;
  }
  let file = path.join(DIST, urlPath);
  if (!file.startsWith(DIST)) {
    response.writeHead(403).end();
    return;
  }
  if (fs.existsSync(file) && fs.statSync(file).isDirectory()) file = path.join(file, 'index.html');
  if (!fs.existsSync(file)) {
    response.writeHead(404).end();
    return;
  }
  response.writeHead(200, { 'Content-Type': TYPES[path.extname(file)] ?? 'application/octet-stream' });
  fs.createReadStream(file).pipe(response);
}

const htmlPages = (dir = DIST) =>
  fs.readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) return entry.name === '_astro' ? [] : htmlPages(full);
    return entry.name.endsWith('.html') ? [full] : [];
  });

const toRoute = (file) => `/${path.relative(DIST, file).split(path.sep).join('/')}`.replace(/index\.html$/, '');

const SIDEBAR = path.join(ROOT, 'src/generated/sidebar.json');

// The first page of the sidebar, a page with the sidebar whatever the docs hold.
function sidebarPage() {
  const sidebar = JSON.parse(fs.readFileSync(SIDEBAR, 'utf8'));
  const first = sidebar.flatMap((group) => group.items ?? [group]).find((item) => item.slug !== undefined);
  return `/${first.slug}/`;
}

// The first built page holding the marker, or null when there is no build or the docs have none.
function firstPageWith(marker) {
  if (!fs.existsSync(DIST)) return null;
  const file = htmlPages()
    .sort()
    .find((page) => fs.readFileSync(page, 'utf8').includes(marker));
  return file ? toRoute(file) : null;
}

const CAROUSEL_PAGE = firstPageWith('data-step-carousel=""');
const TABS_PAGE = firstPageWith('data-step-tabs=""');

before(async () => {
  assert.ok(fs.existsSync(SIDEBAR), 'the docs are not synced: run "npm run sync -- <path-to-docs>" and "npm run build" first');
  assert.ok(fs.existsSync(path.join(DIST, 'index.html')), 'dist/ is missing: run "npm run build" first');
  const recorded = fs.existsSync(path.join(ROOT, RECORD)) ? fs.readFileSync(path.join(ROOT, RECORD), 'utf8').trim() : '';
  assert.equal(recorded, sourcesHash(ROOT), 'dist/ is not a build of the current sources: run "npm run build" again');
  server = http.createServer(serve);
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  base = `http://127.0.0.1:${server.address().port}`;
  browser = await chromium.launch({ ignoreDefaultArgs: ['--hide-scrollbars'] });
});

after(async () => {
  await browser?.close();
  await new Promise((resolve) => (server ? server.close(resolve) : resolve()));
});

const countsShown = (page, label) =>
  page.waitForFunction((expected) => [...document.querySelectorAll('[data-star-count]')].every((c) => !c.hidden && c.textContent === expected), label);

// Forces a font from the start of the page, to check the header with fonts wider than those of the test machine, by
// adding a style to every HTML page the browser receives, which works with and without JavaScript.
async function forceFont(context, font) {
  const style = `<style data-forced-font>:root { --sl-font: "${font}", sans-serif !important; } body, .site-title { font-family: "${font}", sans-serif !important; }</style>`;
  await context.route('**/*', async (route) => {
    if (route.request().resourceType() !== 'document') return route.fallback();
    const response = await route.fetch();
    return route.fulfill({ response, body: (await response.text()).replace('</head>', `${style}</head>`) });
  });
}

// The font Chromium really draws the site title with, so a forced font that is missing fails the test.
async function titleFont(page) {
  const cdp = await page.context().newCDPSession(page);
  await cdp.send('DOM.enable');
  await cdp.send('CSS.enable');
  const { root } = await cdp.send('DOM.getDocument');
  const { nodeId } = await cdp.send('DOM.querySelector', { nodeId: root.nodeId, selector: 'header.header .site-title span' });
  const { fonts } = await cdp.send('CSS.getPlatformFontsForNode', { nodeId });
  await cdp.detach();
  return fonts.map((entry) => entry.familyName);
}

const nextFrames = (page) => page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))));

async function openPage(route, width, { stars = WIDEST_STARS, stored, storedAgeMs = 0, font, javaScriptEnabled = true } = {}) {
  const context = await browser.newContext({ viewport: { width, height: 800 }, javaScriptEnabled });
  if (font) await forceFont(context, font);
  const requests = [];
  await context.route('https://api.github.com/**', (route_) => {
    requests.push(route_.request().url());
    return route_.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ stargazers_count: stars }) });
  });
  if (stored !== undefined) {
    // Saved the way an earlier page of the visit saves it, as JSON with the time it was read.
    await context.addInitScript(
      ({ count, ageMs }) => sessionStorage.setItem('arc-mcp-stars', JSON.stringify({ count, at: Date.now() - ageMs })),
      { count: stored, ageMs: storedAgeMs },
    );
  }
  const page = await context.newPage();
  await page.goto(`${base}${route}`);
  return { context, page, requests };
}

test('the test server answers a malformed address with 400 and refuses paths outside dist', async () => {
  const status = (target) =>
    new Promise((resolve) => http.get(`${base}${target}`, (response) => resolve(response.statusCode)).on('error', () => resolve(0)));
  assert.equal(await status('/%E0%A4%A'), 400);
  assert.ok([403, 404].includes(await status('/..%2f..%2fpackage.json')));
});

for (const width of [320, 360, 390, 412, 799]) {
  test(`the mobile menu fits its buttons at ${width}px`, async () => {
    const { context, page } = await openPage(sidebarPage(), width);
    await countsShown(page, WIDEST_LABEL);
    await page.click('button.sl-menu-button');
    const layout = await page.evaluate(() => {
      const pane = document.querySelector('.sidebar-pane');
      const right = pane.getBoundingClientRect().right;
      const links = [...document.querySelectorAll('.mobile-preferences .header-button')];
      return {
        scroll: pane.scrollWidth,
        client: pane.clientWidth,
        clipped: links.filter((link) => link.getBoundingClientRect().right > right + 0.5).length,
        labels: links.map((link) => getComputedStyle(link.querySelector('.label')).position),
      };
    });
    await context.close();
    assert.ok(layout.scroll <= layout.client, `the menu scrolls sideways: ${layout.scroll} > ${layout.client}`);
    assert.equal(layout.clipped, 0);
    assert.deepEqual(layout.labels, ['static', 'static', 'static']);
  });
}

// What the header shows at each level of src/lib/header-fit.mjs: the words shown and whether the star count shows.
const LEVEL_LAYOUT = {
  0: { labels: ['static', 'static', 'static'], count: true },
  1: { labels: ['static', 'absolute', 'absolute'], count: false },
  2: { labels: ['absolute', 'absolute', 'absolute'], count: false },
};

const measureHeader = (page) =>
  page.evaluate(() => {
    const header = document.querySelector('header.header');
    const title = header.querySelector('.site-title span') ?? header.querySelector('.site-title');
    const links = [...header.querySelectorAll('.header-button')];
    const box = header.getBoundingClientRect();
    const right = box.right - parseFloat(getComputedStyle(header).paddingRight);
    const fits = () => title.scrollWidth <= title.clientWidth + 0.5 && header.querySelector('.right-group').getBoundingClientRect().right <= right + 0.5;
    const holder = header.querySelector('.header-links');
    const level = holder.dataset.fit;
    // The level before this one must not fit, or the header gave up more than it had to.
    let previousFits = null;
    if (level !== undefined && level !== '0') {
      holder.dataset.fit = String(Number(level) - 1);
      previousFits = fits();
      holder.dataset.fit = level;
    }
    return {
      level,
      previousFits,
      fits: fits(),
      rows: new Set(links.map((link) => Math.round(link.getBoundingClientRect().top))).size,
      heights: new Set(links.map((link) => Math.round(link.getBoundingClientRect().height))).size,
      top: Math.min(...links.map((link) => link.getBoundingClientRect().top)),
      bottom: Math.max(...links.map((link) => link.getBoundingClientRect().bottom)),
      headerBottom: box.bottom,
      scroll: document.documentElement.scrollWidth,
      client: document.documentElement.clientWidth,
      labels: links.map((link) => getComputedStyle(link.querySelector('.label')).position),
      count: getComputedStyle(header.querySelector('.star-count')).display !== 'none',
      narrowest: Math.min(...links.map((link) => link.getBoundingClientRect().width)),
    };
  });

// The default font of the test machine, Liberation Sans, the fallback for Arial on Linux and the font of CI, and
// DejaVu Sans, the widest common fallback.
for (const font of [null, 'Liberation Sans', 'DejaVu Sans']) {
  for (const [name, route] of [['the first page of the sidebar', sidebarPage], ['the home page', () => '/']]) {
    for (const width of [800, 816, 824, 850, 878, 900, 1000, 1056, 1057, 1100, 1152, 1162, 1280, 1400]) {
      test(`the header of ${name} fits title and buttons at ${width}px${font ? ` with ${font}` : ''}, giving up words only as needed`, async () => {
        const { context, page } = await openPage(route(), width, { font });
        await countsShown(page, WIDEST_LABEL);
        await nextFrames(page);
        const layout = await measureHeader(page);
        const fonts = font ? await titleFont(page) : [];
        await context.close();
        if (font) assert.deepEqual(fonts, [font], `the title is not drawn with ${font}`);
        assert.ok(layout.narrowest >= 24 - 0.01, `a button is ${layout.narrowest}px wide, under the 24px target size`);
        assert.ok(layout.fits, `the site title is cut or the buttons run into the padding at level ${layout.level}`);
        assert.ok(['0', '1', '2'].includes(layout.level), `the header has no level: ${layout.level}`);
        assert.notEqual(layout.previousFits, true, `level ${layout.level} gives up more than needed`);
        assert.deepEqual(layout.labels, LEVEL_LAYOUT[layout.level].labels);
        assert.equal(layout.count, LEVEL_LAYOUT[layout.level].count);
        assert.equal(layout.rows, 1);
        assert.equal(layout.heights, 1, 'the buttons have different heights');
        assert.ok(layout.top >= 0 && layout.bottom <= layout.headerBottom, 'the buttons leave the header');
        assert.ok(layout.scroll <= layout.client, `the page scrolls sideways: ${layout.scroll}`);
        if (font !== 'DejaVu Sans' && width >= 1280) assert.equal(layout.level, '0', 'a wide header does not show every word');
      });
    }
  }
}

test('the header refits when its width changes', async () => {
  const { context, page } = await openPage(sidebarPage(), 1400);
  await countsShown(page, WIDEST_LABEL);
  for (const width of [800, 1400]) {
    await page.setViewportSize({ width, height: 800 });
    await nextFrames(page);
    const layout = await measureHeader(page);
    assert.ok(layout.fits, `the header does not fit after resizing to ${width}px`);
    assert.notEqual(layout.previousFits, true, `the header gives up more than needed after resizing to ${width}px`);
  }
  await context.close();
});

// Without JavaScript the header cannot measure, so up to 73rem it shows the icons only, which fit the widest common
// fonts, and every word from there.
for (const font of [null, 'Liberation Sans', 'DejaVu Sans']) {
  for (const [width, wordsShown] of [[800, false], [900, false], [1056, false], [1168, false], [1169, true], [1280, true], [1400, true]]) {
    test(`without JavaScript the header ${wordsShown ? 'shows' : 'hides'} the words at ${width}px${font ? ` with ${font}` : ''} and fits`, async () => {
      const { context, page } = await openPage(sidebarPage(), width, { javaScriptEnabled: false, font });
      const state = await page.evaluate(() => {
        const header = document.querySelector('header.header');
        const title = header.querySelector('.site-title span') ?? header.querySelector('.site-title');
        const right = header.getBoundingClientRect().right - parseFloat(getComputedStyle(header).paddingRight);
        return {
          fit: header.querySelector('.header-links').dataset.fit ?? null,
          labels: [...header.querySelectorAll('.header-button .label')].map((label) => getComputedStyle(label).position),
          fits: title.scrollWidth <= title.clientWidth + 0.5 && header.querySelector('.right-group').getBoundingClientRect().right <= right + 0.5,
        };
      });
      const fonts = font ? await titleFont(page) : [];
      await context.close();
      if (font) assert.deepEqual(fonts, [font], `the title is not drawn with ${font}`);
      assert.equal(state.fit, null);
      assert.deepEqual(state.labels, Array(3).fill(wordsShown ? 'static' : 'absolute'));
      assert.ok(state.fits, 'the site title is cut or the buttons run into the padding');
    });
  }
}

for (const width of [360, 412, 799]) {
  test(`on a phone ${width}px wide the header shows only the icon of the app, its link still named by the title`, async () => {
    const { context, page } = await openPage(sidebarPage(), width);
    const state = await page.evaluate(() => {
      const link = document.querySelector('header.header .site-title');
      const title = link.querySelector('span').getBoundingClientRect();
      const icon = link.querySelector('img').getBoundingClientRect();
      return { titleShown: title.width > 1 && title.height > 1, icon: [icon.width, icon.height] };
    });
    const named = await page.locator('header.header').getByRole('link', { name: 'Android Remote Control MCP', exact: true }).count();
    await context.close();
    assert.equal(state.titleShown, false, 'the title shows next to the icon');
    assert.deepEqual(state.icon, [32, 32]);
    assert.equal(named, 1, 'the link of the icon is not named by the title');
  });
}

test('the header links keep their accessible names without words', async () => {
  const { context, page } = await openPage(sidebarPage(), 800, { font: 'DejaVu Sans' });
  await countsShown(page, WIDEST_LABEL);
  await nextFrames(page);
  const header = page.locator('header.header');
  await assert.doesNotReject(header.getByRole('link', { name: 'danielealbano.me', exact: true }).waitFor());
  await assert.doesNotReject(header.getByRole('link', { name: /^Star( 99\.9k)?$/ }).waitFor());
  await assert.doesNotReject(header.getByRole('link', { name: 'GitHub', exact: true }).waitFor());
  await context.close();
});

test('the star count comes from GitHub once and fills both copies of the header', async () => {
  const { context, page, requests } = await openPage(sidebarPage(), 1280, { stars: 64636 });
  await countsShown(page, '64.6k');
  const counts = await page.locator('[data-star-count]').allTextContents();
  await context.close();
  assert.deepEqual(counts, ['64.6k', '64.6k']);
  assert.equal(requests.length, 1);
});

test('the star count saved in the last 10 minutes fills both copies of the header without asking GitHub', async () => {
  // 4242 stars, shown as 4.2k, is not the count of the build, so only the saved count can put it there.
  const { context, page, requests } = await openPage(sidebarPage(), 1280, { stored: 4242, storedAgeMs: 9 * 60 * 1000 });
  await countsShown(page, '4.2k');
  await context.close();
  assert.equal(requests.length, 0);
});

test('a star count saved 10 minutes ago or more is read again from GitHub', async () => {
  const { context, page, requests } = await openPage(sidebarPage(), 1280, { stored: 4242, storedAgeMs: 10 * 60 * 1000 });
  await countsShown(page, WIDEST_LABEL);
  const saved = await page.evaluate(() => JSON.parse(sessionStorage.getItem('arc-mcp-stars')).count);
  await context.close();
  assert.equal(requests.length, 1);
  assert.equal(saved, WIDEST_STARS);
});

for (const width of [320, 390, 1280]) {
  test(`the home page does not scroll sideways at ${width}px`, async () => {
    const { context, page } = await openPage('/', width);
    const layout = await page.evaluate(() => ({ scroll: document.documentElement.scrollWidth, client: document.documentElement.clientWidth }));
    await context.close();
    assert.ok(layout.scroll <= layout.client, `the home page is ${layout.scroll}px wide`);
  });
}

const carouselTest = (name, body) => test(name, { skip: CAROUSEL_PAGE ? false : 'the docs have no screenshot walkthrough' }, body);
const tabsTest = (name, body) => test(name, { skip: TABS_PAGE ? false : 'the docs have no walkthroughs in tabs' }, body);

async function openWalkthroughs(route, width, { height = 900, reducedMotion = 'reduce', ...options } = {}) {
  const context = await browser.newContext({ viewport: { width, height }, reducedMotion, ...options });
  await context.route('https://api.github.com/**', (route_) => route_.abort());
  const page = await context.newPage();
  await page.goto(`${base}${route}`);
  return { context, page };
}

// The first carousel of the page that is not in a hidden tab.
const FIRST = '[data-step-carousel]:not([hidden] [data-step-carousel])';

const carouselState = (page) =>
  page.evaluate((selector) => {
    const carousel = document.querySelector(selector);
    return {
      counter: carousel.querySelector('.step-carousel-counter').textContent,
      previousDisabled: carousel.querySelector('.step-carousel-prev').getAttribute('aria-disabled') === 'true',
      nextDisabled: carousel.querySelector('.step-carousel-next').getAttribute('aria-disabled') === 'true',
      current: [...carousel.querySelectorAll('.step-carousel-dot')].findIndex((dot) => dot.getAttribute('aria-current') === 'step'),
    };
  }, FIRST);

const waitForCounter = (page, text) =>
  page.waitForFunction(([selector, expected]) => document.querySelector(selector).querySelector('.step-carousel-counter').textContent === expected, [
    FIRST,
    text,
  ]);

// Shows the panels of every tab group, so carousels in hidden tabs are measured too, and loads the screenshot of the
// step each carousel shows, since the screenshots load lazily and the layout depends on them.
const showEverything = (page) =>
  page.evaluate(async () => {
    for (const panel of document.querySelectorAll('.step-tabs-panel')) panel.hidden = false;
    const images = [...document.querySelectorAll('.step-carousel-track > li:first-child img')];
    for (const image of images) image.loading = 'eager';
    await Promise.all(images.map((image) => image.decode().catch(() => null)));
    await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)));
  });

const firstCarouselSteps = (page) => page.evaluate((selector) => document.querySelector(selector).querySelector('.step-carousel-track').children.length, FIRST);

carouselTest('every walkthrough is a named carousel with lazy screenshots and working controls', async () => {
  const { context, page } = await openWalkthroughs(CAROUSEL_PAGE, 1280);
  const carousels = await page.evaluate(() =>
    [...document.querySelectorAll('[data-step-carousel]')].map((carousel) => ({
      label: carousel.getAttribute('aria-label') ?? '',
      steps: carousel.querySelectorAll('.step-carousel-track > li').length,
      dots: carousel.querySelectorAll('.step-carousel-dot').length,
      lazy: [...carousel.querySelectorAll('img')].every((image) => image.loading === 'lazy'),
      controlsShown: !carousel.querySelector('.step-carousel-controls').hidden,
      counter: carousel.querySelector('.step-carousel-counter').textContent,
      scrollbar: getComputedStyle(carousel.querySelector('.step-carousel-track')).scrollbarWidth,
      unindexed: carousel.querySelector('.step-carousel-controls').hasAttribute('data-pagefind-ignore'),
    })),
  );
  await context.close();
  assert.ok(carousels.length > 0);
  for (const carousel of carousels) {
    assert.ok(carousel.label.length > 0, 'a carousel has no name');
    assert.ok(carousel.steps >= 2);
    assert.equal(carousel.dots, carousel.steps);
    assert.ok(carousel.lazy, `${carousel.label} loads its screenshots eagerly`);
    assert.ok(carousel.controlsShown, `${carousel.label} keeps its controls hidden`);
    assert.equal(carousel.counter, `Step 1 of ${carousel.steps}`);
    assert.equal(carousel.scrollbar, 'none', `${carousel.label} still shows its scrollbar`);
    assert.ok(carousel.unindexed, `${carousel.label} lets the search index its controls`);
  }
});

carouselTest('the carousel buttons and dots move one step at a time and stop at both ends', async () => {
  const { context, page } = await openWalkthroughs(CAROUSEL_PAGE, 1280);
  const steps = await firstCarouselSteps(page);
  const first = page.locator(FIRST).first();
  assert.deepEqual(await carouselState(page), { counter: `Step 1 of ${steps}`, previousDisabled: true, nextDisabled: false, current: 0 });
  await first.getByRole('button', { name: 'Next step' }).click();
  await waitForCounter(page, `Step 2 of ${steps}`);
  assert.deepEqual(await carouselState(page), { counter: `Step 2 of ${steps}`, previousDisabled: false, nextDisabled: steps === 2, current: 1 });
  await first.getByRole('button', { name: `Step ${steps}`, exact: true }).click();
  await waitForCounter(page, `Step ${steps} of ${steps}`);
  assert.deepEqual(await carouselState(page), { counter: `Step ${steps} of ${steps}`, previousDisabled: false, nextDisabled: true, current: steps - 1 });
  // Playwright refuses to click a button marked aria-disabled, so the click comes from the page itself.
  await page.evaluate((selector) => document.querySelector(selector).querySelector('.step-carousel-next').click(), FIRST);
  await page.waitForTimeout(400);
  assert.equal((await carouselState(page)).counter, `Step ${steps} of ${steps}`, 'next moved past the last step');
  await first.getByRole('button', { name: 'Previous step' }).click();
  await waitForCounter(page, `Step ${steps - 1} of ${steps}`);
  const others = await page.evaluate(
    (selector) =>
      [...document.querySelectorAll('[data-step-carousel]')]
        .filter((carousel) => carousel !== document.querySelector(selector))
        .map((carousel) => carousel.querySelector('.step-carousel-counter').textContent),
    FIRST,
  );
  assert.ok(others.every((counter) => counter.startsWith('Step 1 of ')), 'the other carousels moved');
  await context.close();
});

carouselTest('the buttons keep the keyboard focus at both ends of a carousel', async () => {
  const { context, page } = await openWalkthroughs(CAROUSEL_PAGE, 1280);
  const steps = await firstCarouselSteps(page);
  const next = page.locator(FIRST).first().getByRole('button', { name: 'Next step' });
  await next.focus();
  for (let index = 1; index < steps; index += 1) await page.keyboard.press('Enter');
  await waitForCounter(page, `Step ${steps} of ${steps}`);
  const atEnd = await page.evaluate(() => document.activeElement?.getAttribute('aria-label'));
  await page.keyboard.press('Shift+Tab');
  const previousLabel = await page.evaluate(() => document.activeElement?.getAttribute('aria-label'));
  for (let index = 1; index < steps; index += 1) await page.keyboard.press('Enter');
  await waitForCounter(page, `Step 1 of ${steps}`);
  const atStart = await page.evaluate(() => document.activeElement?.getAttribute('aria-label'));
  await context.close();
  assert.equal(atEnd, 'Next step');
  assert.equal(previousLabel, 'Previous step');
  assert.equal(atStart, 'Previous step');
});

carouselTest('the carousel follows the arrow, Home and End keys and a swipe, and the keys do not scroll the page', async () => {
  const { context, page } = await openWalkthroughs(CAROUSEL_PAGE, 1280);
  const steps = await firstCarouselSteps(page);
  const track = page.locator(`${FIRST} .step-carousel-track`).first();
  await track.scrollIntoViewIfNeeded();
  await page.evaluate(() => window.scrollBy(0, -100));
  const scrollY = await page.evaluate(() => window.scrollY);
  await track.focus();
  await page.keyboard.press('ArrowRight');
  await waitForCounter(page, `Step 2 of ${steps}`);
  await page.keyboard.press('End');
  await waitForCounter(page, `Step ${steps} of ${steps}`);
  await page.keyboard.press('Home');
  await waitForCounter(page, `Step 1 of ${steps}`);
  assert.equal(await page.evaluate(() => window.scrollY), scrollY, 'the keys scrolled the page');
  await track.evaluate((element) => {
    element.scrollLeft = element.clientWidth;
  });
  await waitForCounter(page, `Step 2 of ${steps}`);
  await context.close();
});

carouselTest('with reduced motion a step changes at once, and without it two quick clicks still move two steps', async () => {
  const reduced = await openWalkthroughs(CAROUSEL_PAGE, 1280);
  const instant = await reduced.page.evaluate(
    (selector) =>
      new Promise((resolve) => {
        const carousel = document.querySelector(selector);
        const track = carousel.querySelector('.step-carousel-track');
        carousel.querySelector('.step-carousel-next').click();
        requestAnimationFrame(() => resolve(Math.abs(track.scrollLeft - track.clientWidth) < 1));
      }),
    FIRST,
  );
  await reduced.context.close();
  assert.ok(instant, 'the step did not change at once with reduced motion');
  const smooth = await openWalkthroughs(CAROUSEL_PAGE, 1280, { reducedMotion: 'no-preference' });
  const steps = await firstCarouselSteps(smooth.page);
  await smooth.page.evaluate((selector) => {
    const next = document.querySelector(selector).querySelector('.step-carousel-next');
    next.click();
    next.click();
  }, FIRST);
  await waitForCounter(smooth.page, `Step 3 of ${steps}`);
  await smooth.context.close();
});

carouselTest('the counter is announced once for a jump of several steps', async () => {
  const { context, page } = await openWalkthroughs(CAROUSEL_PAGE, 1280, { reducedMotion: 'no-preference' });
  const steps = await firstCarouselSteps(page);
  await page.evaluate((selector) => {
    const counter = document.querySelector(selector).querySelector('.step-carousel-counter');
    window.counterChanges = [];
    new MutationObserver(() => window.counterChanges.push(counter.textContent)).observe(counter, { childList: true, characterData: true, subtree: true });
  }, FIRST);
  await page.locator(`${FIRST} .step-carousel-track`).first().focus();
  await page.keyboard.press('End');
  await waitForCounter(page, `Step ${steps} of ${steps}`);
  await page.waitForTimeout(600);
  const changes = await page.evaluate(() => window.counterChanges);
  await context.close();
  assert.deepEqual(changes, [`Step ${steps} of ${steps}`]);
});

carouselTest('Tab skips the links of the steps out of view, and reaches those of the step shown', async () => {
  const { context, page } = await openWalkthroughs(CAROUSEL_PAGE, 1280);
  const steps = await firstCarouselSteps(page);
  const firstStepLinks = await page.evaluate((selector) => document.querySelector(selector).querySelector('.step-carousel-track > li').querySelectorAll('a[href]').length, FIRST);
  const carousel = page.locator(FIRST).first();
  await carousel.getByRole('button', { name: `Step ${Math.min(3, steps)}`, exact: true }).click();
  await waitForCounter(page, `Step ${Math.min(3, steps)} of ${steps}`);
  await page.locator(`${FIRST} .step-carousel-track`).first().focus();
  await page.keyboard.press('Tab');
  const away = await page.evaluate(() => ({ label: document.activeElement?.getAttribute('aria-label'), inTrack: !!document.activeElement?.closest('.step-carousel-track') }));
  assert.equal(away.inTrack, false, 'Tab went to a link of a step out of view');
  assert.equal((await carouselState(page)).counter, `Step ${Math.min(3, steps)} of ${steps}`);
  if (firstStepLinks > 0) {
    await carousel.getByRole('button', { name: 'Step 1', exact: true }).click();
    await waitForCounter(page, `Step 1 of ${steps}`);
    await page.locator(`${FIRST} .step-carousel-track`).first().focus();
    await page.keyboard.press('Tab');
    const inStep = await page.evaluate(() => !!document.activeElement?.closest('.step-carousel-track > li'));
    assert.ok(inStep, 'Tab skipped the links of the step shown');
  }
  await context.close();
});

carouselTest('a resize keeps the step shown', async () => {
  const { context, page } = await openWalkthroughs(CAROUSEL_PAGE, 1280);
  const steps = await firstCarouselSteps(page);
  const target = Math.min(4, steps);
  await page.locator(FIRST).first().getByRole('button', { name: `Step ${target}`, exact: true }).click();
  await waitForCounter(page, `Step ${target} of ${steps}`);
  for (const width of [800, 1400, 320, 1280]) {
    await page.setViewportSize({ width, height: 900 });
    await page.waitForTimeout(400);
    const state = await page.evaluate((selector) => {
      const track = document.querySelector(selector).querySelector('.step-carousel-track');
      return { counter: document.querySelector(selector).querySelector('.step-carousel-counter').textContent, offset: track.scrollLeft / track.clientWidth };
    }, FIRST);
    assert.equal(state.counter, `Step ${target} of ${steps}`, `the step changed at ${width}px`);
    assert.ok(Math.abs(state.offset - (target - 1)) < 0.02, `the track shows another step at ${width}px`);
  }
  await context.close();
});

for (const width of [320, 390, 800, 1280]) {
  carouselTest(`the carousels fit the page at ${width}px, every step as wide and tall as the others, no screenshot enlarged`, async () => {
    const { context, page } = await openWalkthroughs(CAROUSEL_PAGE, width);
    await showEverything(page);
    const layout = await page.evaluate(() => ({
      scroll: document.documentElement.scrollWidth,
      client: document.documentElement.clientWidth,
      carousels: [...document.querySelectorAll('[data-step-carousel]')].map((carousel) => {
          const track = carousel.querySelector('.step-carousel-track');
          const steps = [...track.children].map((step) => step.getBoundingClientRect());
          const loaded = [...track.querySelectorAll('img')].filter((image) => image.complete && image.naturalWidth > 0);
          return {
            stepsAsWide: steps.every((step) => Math.abs(step.width - track.clientWidth) < 1),
            stepsAsTall: steps.every((step) => Math.abs(step.height - steps[0].height) < 1),
            imagesFit: [...track.querySelectorAll('img')].every((image) => image.getBoundingClientRect().width <= track.clientWidth + 0.5),
            // clientWidth leaves out the border of the screenshot, which is not part of the image.
            notEnlarged: loaded.every((image) => image.clientWidth <= image.naturalWidth + 0.5),
            dotRows: new Set([...carousel.querySelectorAll('.step-carousel-dot')].map((dot) => Math.round(dot.getBoundingClientRect().top))).size,
            loadedImages: loaded.length,
          };
        }),
    }));
    await context.close();
    assert.ok(layout.scroll <= layout.client, `the page is ${layout.scroll}px wide`);
    assert.ok(layout.carousels.length > 0);
    assert.ok(layout.carousels.every((carousel) => carousel.loadedImages > 0), 'a carousel has no loaded screenshot to measure');
    for (const carousel of layout.carousels) {
      assert.ok(carousel.stepsAsWide, 'a step is not as wide as the track');
      assert.ok(carousel.stepsAsTall, 'the steps are not equally tall');
      assert.ok(carousel.imagesFit, 'a screenshot is wider than the track');
      assert.ok(carousel.notEnlarged, 'a screenshot is shown larger than it is');
      assert.equal(carousel.dotRows, 1, 'the dots wrap or are misaligned');
    }
  });
}

carouselTest('on a 360 by 640 phone the text of a step, its screenshot and the next button fit the screen together', async () => {
  const { context, page } = await openWalkthroughs(CAROUSEL_PAGE, 360, { height: 640 });
  await showEverything(page);
  const fits = await page.evaluate(() => {
    const bars = ['header.header', 'mobile-starlight-toc'].map((selector) => document.querySelector(selector)?.getBoundingClientRect().height ?? 0);
    const room = window.innerHeight - bars.reduce((a, b) => a + b, 0);
    return [...document.querySelectorAll('[data-step-carousel]')].map((carousel) => {
      const image = carousel.querySelector('.step-carousel-track > li:first-child img');
      const text = carousel.querySelector('.step-carousel-track > li > p').getBoundingClientRect();
      const next = carousel.querySelector('.step-carousel-next').getBoundingClientRect();
      return { label: carousel.getAttribute('aria-label'), loaded: image.complete && image.naturalWidth > 0, need: next.bottom - text.top, room };
    });
  });
  await context.close();
  for (const { label, loaded, need, room } of fits) {
    assert.ok(loaded, `${label} has not loaded its first screenshot`);
    assert.ok(need <= room, `${label} needs ${need}px of the ${room}px on screen`);
  }
});

for (const colorScheme of ['light', 'dark']) {
  carouselTest(`the dots stand out from their card in the ${colorScheme} theme, the current one by its shape too`, async () => {
    const { context, page } = await openWalkthroughs(CAROUSEL_PAGE, 1280, { colorScheme });
    const dots = await page.evaluate((selector) => {
      const rgb = (value) => value.match(/[\d.]+/g).slice(0, 3).map(Number);
      const luminance = ([r, g, b]) =>
        [r, g, b].map((c) => (c / 255 <= 0.03928 ? c / 255 / 12.92 : ((c / 255 + 0.055) / 1.055) ** 2.4)).reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i], 0);
      const contrast = (a, b) => {
        const [high, low] = [luminance(a), luminance(b)].sort((x, y) => y - x);
        return (high + 0.05) / (low + 0.05);
      };
      const carousel = document.querySelector(selector);
      // The dots sit on the card of the carousel, or on the page if the card has no background of its own.
      const card = getComputedStyle(carousel).backgroundColor;
      const background = rgb(card === 'transparent' || card.endsWith(', 0)') ? getComputedStyle(document.body).backgroundColor : card);
      const all = [...carousel.querySelectorAll('.step-carousel-dot')].map((dot) => getComputedStyle(dot, '::before'));
      const current = carousel.querySelector('.step-carousel-dot[aria-current="step"]');
      const currentMark = getComputedStyle(current, '::before');
      const other = all.find((mark) => mark !== currentMark && mark.width !== currentMark.width) ?? all[1];
      return {
        inactive: contrast(rgb(other.backgroundColor), background),
        current: contrast(rgb(currentMark.backgroundColor), background),
        wider: parseFloat(currentMark.width) > parseFloat(other.width),
      };
    }, FIRST);
    await context.close();
    assert.ok(dots.inactive >= 3, `the dots have a contrast of ${dots.inactive.toFixed(2)}:1`);
    assert.ok(dots.current >= 3, `the current dot has a contrast of ${dots.current.toFixed(2)}:1`);
    assert.ok(dots.wider, 'the current dot differs by colour alone');
  });
}

carouselTest('on paper every step of every walkthrough shows, one below the other, without the controls', async () => {
  const { context, page } = await openWalkthroughs(CAROUSEL_PAGE, 1280);
  await page.emulateMedia({ media: 'print' });
  const printed = await page.evaluate(() => ({
    controls: [...document.querySelectorAll('.step-carousel-controls, .step-tabs-list')].every((element) => getComputedStyle(element).display === 'none'),
    hiddenPanels: [...document.querySelectorAll('.step-tabs-panel')].filter((panel) => getComputedStyle(panel).display === 'none').length,
    hiddenHeadings: [...document.querySelectorAll('.step-tabs-panel')].filter((panel) => {
      const box = panel.firstElementChild.getBoundingClientRect();
      return box.width <= 1 || box.height <= 1;
    }).length,
    stacked: [...document.querySelectorAll('.step-carousel-track')].every((track) => {
      const steps = [...track.children].map((step) => step.getBoundingClientRect());
      return steps.every((step, index) => index === 0 || step.top >= steps[index - 1].bottom - 0.5) && steps.every((step) => Math.abs(step.left - steps[0].left) < 1);
    }),
  }));
  await context.close();
  assert.deepEqual(printed, { controls: true, hiddenPanels: 0, hiddenHeadings: 0, stacked: true });
});

carouselTest('without JavaScript the controls and the tabs stay hidden, every walkthrough shows and its track scrolls', async () => {
  const { context, page } = await openWalkthroughs(CAROUSEL_PAGE, 1280, { javaScriptEnabled: false });
  const state = await page.evaluate(() => {
    const track = document.querySelector('[data-step-carousel] .step-carousel-track');
    return {
      controlsShown: [...document.querySelectorAll('.step-carousel-controls, .step-tabs-list')].some((element) => getComputedStyle(element).display !== 'none'),
      hiddenPanels: [...document.querySelectorAll('.step-tabs-panel')].filter((panel) => panel.offsetParent === null).length,
      scrollable: track.scrollWidth > track.clientWidth,
      overflow: getComputedStyle(track).overflowX,
      scrollbar: getComputedStyle(track).scrollbarWidth,
    };
  });
  await context.close();
  assert.deepEqual(state, { controlsShown: false, hiddenPanels: 0, scrollable: true, overflow: 'auto', scrollbar: 'thin' });
});

const tabsState = (page) =>
  page.evaluate(() =>
    [...document.querySelectorAll('[data-step-tabs]')].map((group) => ({
      tabs: [...group.querySelectorAll('[role="tab"]')].map((tab) => ({ name: tab.textContent, selected: tab.getAttribute('aria-selected') === 'true', tabIndex: tab.tabIndex })),
      shown: [...group.querySelectorAll('[role="tabpanel"]')].map((panel) => !panel.hidden && panel.offsetParent !== null),
    })),
  );

tabsTest('each group of ways shows its first tab and only its panel, with the tabs named after the subsections', async () => {
  const { context, page } = await openWalkthroughs(TABS_PAGE, 1280);
  const groups = await tabsState(page);
  const headings = await page.evaluate(() =>
    [...document.querySelectorAll('[data-step-tabs]')].map((group) =>
      [...group.querySelectorAll('[role="tabpanel"]')].map((panel) => {
        // The heading, or the wrapper Starlight puts around it, is the first child of its panel, clipped to 1px.
        const box = panel.firstElementChild.getBoundingClientRect();
        return { text: panel.querySelector('h3').textContent.trim(), hidden: box.width <= 1 && box.height <= 1 };
      }),
    ),
  );
  await context.close();
  assert.ok(groups.length > 0);
  groups.forEach((group, index) => {
    assert.ok(group.tabs.length >= 2);
    assert.deepEqual(
      group.tabs.map((tab) => [tab.selected, tab.tabIndex]),
      group.tabs.map((_, tabIndex) => (tabIndex === 0 ? [true, 0] : [false, -1])),
    );
    assert.deepEqual(group.shown, group.tabs.map((_, tabIndex) => tabIndex === 0));
    assert.deepEqual(
      group.tabs.map((tab) => tab.name),
      headings[index].map((heading) => heading.text),
    );
    assert.ok(headings[index].every((heading) => heading.hidden), 'a panel shows a heading that repeats its tab');
  });
});

tabsTest('a click or the arrow, Home and End keys switch the tab and its panel', async () => {
  const { context, page } = await openWalkthroughs(TABS_PAGE, 1280);
  const group = page.locator('[data-step-tabs]').first();
  const count = await group.getByRole('tab').count();
  await group.getByRole('tab').nth(1).click();
  let state = (await tabsState(page))[0];
  assert.deepEqual(state.shown, state.tabs.map((_, index) => index === 1));
  assert.ok(state.tabs[1].selected);
  await group.getByRole('tab').nth(1).focus();
  const scrollY = await page.evaluate(() => window.scrollY);
  await page.keyboard.press('ArrowRight');
  state = (await tabsState(page))[0];
  const afterRight = (2 % count);
  assert.ok(state.tabs[afterRight].selected && state.shown[afterRight]);
  assert.equal(await page.evaluate(() => document.activeElement?.getAttribute('aria-selected')), 'true');
  await page.keyboard.press('Home');
  assert.ok((await tabsState(page))[0].tabs[0].selected);
  await page.keyboard.press('End');
  assert.ok((await tabsState(page))[0].tabs[count - 1].selected);
  await page.keyboard.press('ArrowLeft');
  assert.ok((await tabsState(page))[0].tabs[count - 2].selected);
  assert.equal(await page.evaluate(() => window.scrollY), scrollY, 'the keys of the tabs scrolled the page');
  const otherGroups = (await tabsState(page)).slice(1);
  assert.ok(otherGroups.every((other) => other.tabs[0].selected), 'switching a tab switched another group');
  await context.close();
});

tabsTest('the carousel of a tab opened later shows its first step at the full width', async () => {
  const { context, page } = await openWalkthroughs(TABS_PAGE, 1280);
  await page.locator('[data-step-tabs]').first().getByRole('tab').nth(1).click();
  await page.waitForTimeout(300);
  const state = await page.evaluate(() => {
    const panel = document.querySelector('[data-step-tabs] [role="tabpanel"]:not([hidden])');
    const track = panel.querySelector('.step-carousel-track');
    const step = track.children[0].getBoundingClientRect();
    return { width: track.clientWidth, step: step.width, offset: track.scrollLeft, counter: panel.querySelector('.step-carousel-counter').textContent };
  });
  await context.close();
  assert.ok(state.width > 0 && Math.abs(state.step - state.width) < 1);
  assert.equal(state.offset, 0);
  assert.match(state.counter, /^Step 1 of \d+$/);
});

tabsTest('a link to a heading in a hidden tab opens that tab', async () => {
  const id = await (async () => {
    const { context, page } = await openWalkthroughs(TABS_PAGE, 1280);
    const found = await page.evaluate(() => document.querySelector('[data-step-tabs] [role="tabpanel"][hidden] h3[id]')?.id);
    await context.close();
    return found;
  })();
  assert.ok(id, 'no heading with an id in a hidden tab');
  const { context, page } = await openWalkthroughs(`${TABS_PAGE}#${id}`, 1280);
  const opened = await page.evaluate((target) => {
    const panel = document.getElementById(target).closest('[role="tabpanel"]');
    return !panel.hidden && document.getElementById(panel.getAttribute('aria-labelledby')).getAttribute('aria-selected') === 'true';
  }, id);
  await page.evaluate(() => {
    window.location.hash = '';
  });
  const first = await page.evaluate(() => document.querySelector('[data-step-tabs] [role="tab"]').click());
  assert.equal(first, undefined);
  await page.evaluate((target) => {
    window.location.hash = target;
  }, id);
  await page.waitForTimeout(200);
  const reopened = await page.evaluate((target) => !document.getElementById(target).closest('[role="tabpanel"]').hidden, id);
  await context.close();
  assert.ok(opened, 'the link did not open its tab');
  assert.ok(reopened, 'a change of the address did not open the tab');
});

tabsTest('Tab from a tab goes to something visible, never to the anchor of a hidden heading', async () => {
  const { context, page } = await openWalkthroughs(TABS_PAGE, 1280);
  await page.locator('[data-step-tabs] [role="tab"][aria-selected="true"]').first().focus();
  await page.keyboard.press('Tab');
  const focused = await page.evaluate(() => {
    const element = document.activeElement;
    const box = element.getBoundingClientRect();
    const heading = element.closest('.step-tabs-panel > :first-child');
    return { inHiddenHeading: heading !== null && heading.getBoundingClientRect().width <= 1, width: box.width, height: box.height };
  });
  const anchors = await page.evaluate(() =>
    [...document.querySelectorAll('[data-step-tabs] .step-tabs-panel > :first-child a[href]')].map((link) => link.getAttribute('tabindex')),
  );
  await context.close();
  assert.equal(focused.inHiddenHeading, false, 'Tab went to the anchor link of a hidden heading');
  assert.ok(focused.width > 1 && focused.height > 1);
  assert.ok(anchors.length > 0 && anchors.every((tabindex) => tabindex === '-1'), 'an anchor of a hidden heading can take the focus');
});

tabsTest('following the same link to a hidden tab again opens it again', async () => {
  const { context, page } = await openWalkthroughs(TABS_PAGE, 1280);
  const id = await page.evaluate(() => document.querySelector('[data-step-tabs] [role="tabpanel"][hidden] h3[id]')?.id);
  assert.ok(id, 'no heading with an id in a hidden tab');
  await page.evaluate((target) => {
    const link = document.createElement('a');
    link.href = `#${target}`;
    link.id = 'test-link';
    link.textContent = 'link';
    document.querySelector('main').prepend(link);
  }, id);
  const shown = () => page.evaluate((target) => !document.getElementById(target).closest('[role="tabpanel"]').hidden, id);
  await page.click('#test-link');
  assert.ok(await shown(), 'the first click did not open the tab');
  await page.evaluate((target) => {
    const group = document.getElementById(target).closest('[data-step-tabs]');
    group.querySelector('[role="tab"]').click();
  }, id);
  assert.equal(await shown(), false);
  await page.click('#test-link');
  assert.ok(await shown(), 'the second click on the same link did not open the tab');
  await context.close();
});

tabsTest('a malformed address does not stop links from opening hidden tabs', async () => {
  const { context, page } = await openWalkthroughs(`${TABS_PAGE}#%`, 1280);
  const id = await page.evaluate(() => document.querySelector('[data-step-tabs] [role="tabpanel"][hidden] h3[id]')?.id);
  assert.ok(id, 'no heading with an id in a hidden tab');
  await page.evaluate((target) => {
    window.location.hash = target;
  }, id);
  await page.waitForTimeout(200);
  const opened = await page.evaluate((target) => !document.getElementById(target).closest('[role="tabpanel"]').hidden, id);
  await context.close();
  assert.ok(opened);
});

tabsTest('showing a tab again after a resize does not announce its counter again', async () => {
  const { context, page } = await openWalkthroughs(TABS_PAGE, 1280);
  const group = page.locator('[data-step-tabs]').first();
  await group.getByRole('tab').nth(1).click();
  await page.waitForTimeout(300);
  await page.evaluate(() => {
    const counter = document.querySelector('[data-step-tabs] [role="tabpanel"]:not([hidden]) .step-carousel-counter');
    window.counterChanges = 0;
    new MutationObserver(() => {
      window.counterChanges += 1;
    }).observe(counter, { childList: true, characterData: true, subtree: true });
  });
  await group.getByRole('tab').nth(0).click();
  await page.setViewportSize({ width: 900, height: 900 });
  await page.waitForTimeout(300);
  await group.getByRole('tab').nth(1).click();
  await page.waitForTimeout(600);
  const changes = await page.evaluate(() => window.counterChanges);
  await context.close();
  assert.equal(changes, 0);
});

const DEMO_CLIP = (index) => `[data-demo-clips] a[data-demo-index="${index}"]`;
const DEMO_FILES = ['/assets/demo-reddit-post.gif', '/assets/demo-install-booking.gif', '/assets/demo-flight-search.gif'];

// The demos dialog of the home page: whether it is open, its counter, the clip its track shows and what holds the focus.
const demosState = (page) =>
  page.evaluate(() => {
    const dialog = document.querySelector('[data-demo-lightbox]');
    const track = dialog.querySelector('.step-carousel-track');
    const focused = document.activeElement;
    return {
      open: dialog.open,
      counter: dialog.querySelector('.step-carousel-counter').textContent,
      shown: track.clientWidth > 0 ? Math.round(track.scrollLeft / track.clientWidth) : null,
      focus: focused === track ? 'track' : (focused.getAttribute('data-demo-index') ?? focused.tagName),
    };
  });

// Waits until the counter of the demos reads the given text, which happens once their track has stopped, and lets the
// assertions that follow report a counter that never gets there.
const demosCounter = (page, text) =>
  page
    .waitForFunction((expected) => document.querySelector('[data-demo-lightbox] .step-carousel-counter').textContent === expected, text, { timeout: 3000 })
    .catch(() => null);

for (const index of [0, 2]) {
  test(`a click on demo clip ${index + 1} of the home page opens the demos at that clip, with the focus on their carousel`, async () => {
    const { context, page } = await openPage('/', 1280);
    await page.click(DEMO_CLIP(index));
    await demosCounter(page, `Demo ${index + 1} of 3`);
    const state = await demosState(page);
    await context.close();
    assert.deepEqual(state, { open: true, counter: `Demo ${index + 1} of 3`, shown: index, focus: 'track' });
  });
}

test('the arrow keys and the buttons move between the demos', async () => {
  const { context, page } = await openPage('/', 1280);
  await page.click(DEMO_CLIP(0));
  await page.waitForTimeout(300);
  await page.keyboard.press('ArrowRight');
  await demosCounter(page, 'Demo 2 of 3');
  const afterKey = await demosState(page);
  await page.click('[data-demo-lightbox] .step-carousel-next');
  await demosCounter(page, 'Demo 3 of 3');
  const afterButton = await demosState(page);
  const ends = await page.evaluate(() => {
    const dialog = document.querySelector('[data-demo-lightbox]');
    return {
      next: dialog.querySelector('.step-carousel-next').getAttribute('aria-disabled'),
      current: [...dialog.querySelectorAll('.step-carousel-dot')].map((dot) => dot.getAttribute('aria-current')),
    };
  });
  await context.close();
  assert.equal(afterKey.counter, 'Demo 2 of 3');
  assert.equal(afterKey.shown, 1);
  assert.equal(afterButton.counter, 'Demo 3 of 3');
  assert.equal(afterButton.shown, 2);
  assert.deepEqual(ends, { next: 'true', current: [null, null, 'true'] });
});

for (const [name, close] of [
  ['Escape', (page) => page.keyboard.press('Escape')],
  ['the close button', (page) => page.click('[data-demo-lightbox-close]')],
  ['a click on the backdrop', (page) => page.mouse.click(10, 400)],
]) {
  test(`${name} closes the demos and gives the focus back to the clip they were opened from`, async () => {
    const { context, page } = await openPage('/', 1280);
    await page.click(DEMO_CLIP(1));
    await page.waitForTimeout(300);
    await close(page);
    const state = await demosState(page);
    await context.close();
    assert.equal(state.open, false);
    assert.equal(state.focus, '1');
  });
}

test('a click inside the demos, on a clip or on the title, leaves them open', async () => {
  const { context, page } = await openPage('/', 1280);
  await page.click(DEMO_CLIP(1));
  await page.waitForTimeout(300);
  await page.click('[data-demo-lightbox] .step-carousel-slide:nth-child(2) img');
  await page.click('[data-demo-lightbox] .demo-lightbox-title');
  const state = await demosState(page);
  await context.close();
  assert.equal(state.open, true);
});

test('on a 360 by 640 phone the open demos fit the screen with their buttons, and the page behind does not scroll', async () => {
  const { context, page } = await openPage('/', 360);
  await page.setViewportSize({ width: 360, height: 640 });
  await page.click(DEMO_CLIP(0));
  await page.waitForTimeout(400);
  const fit = await page.evaluate(() => {
    const dialog = document.querySelector('[data-demo-lightbox]');
    const box = dialog.getBoundingClientRect();
    const next = dialog.querySelector('.step-carousel-next').getBoundingClientRect();
    return {
      inside: box.top >= 0 && box.left >= 0 && box.bottom <= innerHeight && box.right <= innerWidth,
      nextShown: next.bottom <= box.bottom && next.top >= box.top,
      pageScrolls: getComputedStyle(document.documentElement).overflow !== 'hidden',
    };
  });
  await context.close();
  assert.deepEqual(fit, { inside: true, nextShown: true, pageScrolls: false });
});

test('without JavaScript every demo clip is a link to its full clip and the demos stay closed', async () => {
  const { context, page } = await openPage('/', 1280, { javaScriptEnabled: false });
  const state = await page.evaluate(() => ({
    links: [...document.querySelectorAll('[data-demo-clips] a')].map((link) => link.getAttribute('href')),
    open: document.querySelector('[data-demo-lightbox]').open,
    height: document.querySelector('[data-demo-lightbox]').getBoundingClientRect().height,
  }));
  await context.close();
  assert.deepEqual(state, { links: DEMO_FILES, open: false, height: 0 });
});
