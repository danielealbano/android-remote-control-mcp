// Checks the built site in Chromium, with classic scrollbars: the header links and the mobile menu at the widths
// where their layout changes, with the widest star count, without cutting the site title, the star count read from
// GitHub, the screenshot carousels of the page that has them, and that the home page and that page do not scroll
// sideways. It never depends on a page of the docs by name: it takes the first page of the sidebar, and finds the
// carousels by looking for them. Run it after "npm run build" with "npm run test:site".
import assert from 'node:assert/strict';
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';

const ROOT = fileURLToPath(new URL('../', import.meta.url));
const DIST = path.join(ROOT, 'dist') + path.sep;
const SOURCES = ['src', 'public', 'astro.config.mjs', 'package.json'];
const TYPES = { '.html': 'text/html', '.css': 'text/css', '.js': 'text/javascript', '.svg': 'image/svg+xml', '.png': 'image/png', '.gif': 'image/gif', '.json': 'application/json' };
// The widest count formatStars gives is five characters, such as 99.9k.
const WIDEST_STARS = 99949;
const WIDEST_LABEL = '99.9k';

let server;
let browser;
let base;

function newestSource(entry) {
  const stat = fs.statSync(entry);
  if (!stat.isDirectory()) return { file: entry, time: stat.mtimeMs };
  return fs
    .readdirSync(entry)
    .map((name) => newestSource(path.join(entry, name)))
    .reduce((newest, candidate) => (candidate.time > newest.time ? candidate : newest), { file: entry, time: 0 });
}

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

// The first page of the sidebar, a page with the sidebar whatever the docs hold.
const SIDEBAR_PAGE = (() => {
  const sidebar = JSON.parse(fs.readFileSync(path.join(ROOT, 'src/generated/sidebar.json'), 'utf8'));
  const first = sidebar.flatMap((group) => group.items ?? [group]).find((item) => item.slug !== undefined);
  return `/${first.slug}/`;
})();

// The first built page with a screenshot carousel, or null when the docs have none.
const CAROUSEL_PAGE = (() => {
  if (!fs.existsSync(DIST)) return null;
  const file = htmlPages()
    .sort()
    .find((page) => fs.readFileSync(page, 'utf8').includes('data-step-carousel=""'));
  return file ? toRoute(file) : null;
})();

before(async () => {
  assert.ok(fs.existsSync(path.join(DIST, 'index.html')), 'dist/ is missing: run "npm run build" first');
  const built = fs.statSync(path.join(DIST, 'index.html')).mtimeMs;
  const newest = SOURCES.map((entry) => newestSource(path.join(ROOT, entry))).reduce((a, b) => (b.time > a.time ? b : a));
  assert.ok(newest.time <= built, `dist/ is older than ${path.relative(ROOT, newest.file)}: run "npm run build" again`);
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

async function openPage(route, width, { stars = WIDEST_STARS, stored } = {}) {
  const context = await browser.newContext({ viewport: { width, height: 800 } });
  const requests = [];
  await context.route('https://api.github.com/**', (route_) => {
    requests.push(route_.request().url());
    return route_.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ stargazers_count: stars }) });
  });
  if (stored !== undefined) {
    await context.addInitScript((value) => sessionStorage.setItem('arc-mcp-stars', value), String(stored));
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
    const { context, page } = await openPage(SIDEBAR_PAGE, width);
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

for (const route of [SIDEBAR_PAGE, '/']) {
  for (const [width, wordsShown] of [[800, false], [831, false], [900, false], [1000, false], [1056, false], [1057, true], [1100, true], [1280, true], [1400, true]]) {
    test(`the header of ${route} fits title and buttons at ${width}px, ${wordsShown ? 'with' : 'without'} words`, async () => {
      const { context, page } = await openPage(route, width);
      await countsShown(page, WIDEST_LABEL);
      const layout = await page.evaluate(() => {
        const header = document.querySelector('header.header');
        const title = header.querySelector('.site-title span') ?? header.querySelector('.site-title');
        const links = [...header.querySelectorAll('.header-button')];
        const group = header.querySelector('.right-group').getBoundingClientRect();
        const box = header.getBoundingClientRect();
        return {
          rows: new Set(links.map((link) => Math.round(link.getBoundingClientRect().top))).size,
          heights: new Set(links.map((link) => Math.round(link.getBoundingClientRect().height))).size,
          titleCut: title.scrollWidth > title.clientWidth + 0.5,
          overflow: group.right - (box.right - parseFloat(getComputedStyle(header).paddingRight)),
          top: Math.min(...links.map((link) => link.getBoundingClientRect().top)),
          bottom: Math.max(...links.map((link) => link.getBoundingClientRect().bottom)),
          headerBottom: box.bottom,
          scroll: document.documentElement.scrollWidth,
          client: document.documentElement.clientWidth,
          labels: links.map((link) => getComputedStyle(link.querySelector('.label')).position),
        };
      });
      await context.close();
      assert.equal(layout.rows, 1);
      assert.equal(layout.heights, 1, 'the buttons have different heights');
      assert.equal(layout.titleCut, false, 'the site title is cut');
      assert.ok(layout.overflow <= 0.5, `the right of the header runs ${layout.overflow}px into its padding`);
      assert.ok(layout.top >= 0 && layout.bottom <= layout.headerBottom, 'the buttons leave the header');
      assert.ok(layout.scroll <= layout.client, `the page scrolls sideways: ${layout.scroll}`);
      assert.deepEqual(layout.labels, Array(3).fill(wordsShown ? 'static' : 'absolute'));
    });
  }
}

test('the header links keep their accessible names without words', async () => {
  const { context, page } = await openPage(SIDEBAR_PAGE, 900);
  await countsShown(page, WIDEST_LABEL);
  const header = page.locator('header.header');
  await assert.doesNotReject(header.getByRole('link', { name: 'danielealbano.me', exact: true }).waitFor());
  await assert.doesNotReject(header.getByRole('link', { name: `Star ${WIDEST_LABEL}`, exact: true }).waitFor());
  await assert.doesNotReject(header.getByRole('link', { name: 'GitHub', exact: true }).waitFor());
  await context.close();
});

test('the star count comes from GitHub once and fills both copies of the header', async () => {
  const { context, page, requests } = await openPage(SIDEBAR_PAGE, 1280, { stars: 64636 });
  await countsShown(page, '64.6k');
  const counts = await page.locator('[data-star-count]').allTextContents();
  await context.close();
  assert.deepEqual(counts, ['64.6k', '64.6k']);
  assert.equal(requests.length, 1);
});

test('the star count stored for the visit fills both copies of the header without asking GitHub', async () => {
  // 4242 stars, shown as 4.2k, is not the count of the build, so only the stored count can put it there.
  const { context, page, requests } = await openPage(SIDEBAR_PAGE, 1280, { stored: 4242 });
  await countsShown(page, '4.2k');
  await context.close();
  assert.equal(requests.length, 0);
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

async function openCarouselPage(width, options = {}) {
  const context = await browser.newContext({ viewport: { width, height: 900 }, reducedMotion: 'reduce', ...options });
  await context.route('https://api.github.com/**', (route) => route.abort());
  const page = await context.newPage();
  await page.goto(`${base}${CAROUSEL_PAGE}`);
  return { context, page };
}

const carouselState = (page) =>
  page.evaluate(() => {
    const carousel = document.querySelector('[data-step-carousel]');
    return {
      counter: carousel.querySelector('.step-carousel-counter').textContent,
      previousDisabled: carousel.querySelector('.step-carousel-prev').disabled,
      nextDisabled: carousel.querySelector('.step-carousel-next').disabled,
      current: [...carousel.querySelectorAll('.step-carousel-dot')].findIndex((dot) => dot.getAttribute('aria-current') === 'step'),
    };
  });

const waitForCounter = (page, text) =>
  page.waitForFunction((expected) => document.querySelector('[data-step-carousel] .step-carousel-counter').textContent === expected, text);

const firstCarouselSteps = (page) => page.evaluate(() => document.querySelector('[data-step-carousel] .step-carousel-track').children.length);

carouselTest('every walkthrough is a named carousel with lazy screenshots and working controls', async () => {
  const { context, page } = await openCarouselPage(1280);
  const carousels = await page.evaluate(() =>
    [...document.querySelectorAll('[data-step-carousel]')].map((carousel) => ({
      label: carousel.getAttribute('aria-label') ?? '',
      steps: carousel.querySelectorAll('.step-carousel-track > li').length,
      dots: carousel.querySelectorAll('.step-carousel-dot').length,
      lazy: [...carousel.querySelectorAll('img')].every((image) => image.loading === 'lazy'),
      controlsShown: !carousel.querySelector('.step-carousel-controls').hidden,
      counter: carousel.querySelector('.step-carousel-counter').textContent,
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
  }
});

carouselTest('the carousel buttons and dots move one step at a time and stop at both ends', async () => {
  const { context, page } = await openCarouselPage(1280);
  const steps = await firstCarouselSteps(page);
  const first = page.locator('[data-step-carousel]').first();
  assert.deepEqual(await carouselState(page), { counter: `Step 1 of ${steps}`, previousDisabled: true, nextDisabled: false, current: 0 });
  await first.getByRole('button', { name: 'Next step' }).click();
  await waitForCounter(page, `Step 2 of ${steps}`);
  assert.deepEqual(await carouselState(page), { counter: `Step 2 of ${steps}`, previousDisabled: false, nextDisabled: steps === 2, current: 1 });
  await first.getByRole('button', { name: `Step ${steps}`, exact: true }).click();
  await waitForCounter(page, `Step ${steps} of ${steps}`);
  assert.deepEqual(await carouselState(page), { counter: `Step ${steps} of ${steps}`, previousDisabled: false, nextDisabled: true, current: steps - 1 });
  await first.getByRole('button', { name: 'Previous step' }).click();
  await waitForCounter(page, `Step ${steps - 1} of ${steps}`);
  const others = await page.evaluate(() =>
    [...document.querySelectorAll('[data-step-carousel]')].slice(1).map((carousel) => carousel.querySelector('.step-carousel-counter').textContent),
  );
  assert.ok(others.every((counter) => counter.startsWith('Step 1 of ')), 'the other carousels moved');
  await context.close();
});

carouselTest('the carousel follows the arrow, Home and End keys and a swipe of the track', async () => {
  const { context, page } = await openCarouselPage(1280);
  const steps = await firstCarouselSteps(page);
  const track = page.locator('.step-carousel-track').first();
  await track.focus();
  await page.keyboard.press('ArrowRight');
  await waitForCounter(page, `Step 2 of ${steps}`);
  await page.keyboard.press('End');
  await waitForCounter(page, `Step ${steps} of ${steps}`);
  await page.keyboard.press('Home');
  await waitForCounter(page, `Step 1 of ${steps}`);
  await track.evaluate((element) => {
    element.scrollLeft = element.clientWidth;
  });
  await waitForCounter(page, `Step 2 of ${steps}`);
  await context.close();
});

for (const width of [320, 390, 800, 1280]) {
  carouselTest(`the carousels fit the page at ${width}px, every step as wide as the track and the dots on one line`, async () => {
    const { context, page } = await openCarouselPage(width);
    const layout = await page.evaluate(() => ({
      scroll: document.documentElement.scrollWidth,
      client: document.documentElement.clientWidth,
      carousels: [...document.querySelectorAll('[data-step-carousel]')].map((carousel) => {
        const track = carousel.querySelector('.step-carousel-track');
        const tops = [...carousel.querySelectorAll('.step-carousel-dot')].map((dot) => Math.round(dot.getBoundingClientRect().top));
        return {
          stepsAsWide: [...track.children].every((step) => Math.abs(step.getBoundingClientRect().width - track.clientWidth) < 1),
          imagesFit: [...track.querySelectorAll('img')].every((image) => image.getBoundingClientRect().width <= track.clientWidth + 0.5),
          dotRows: new Set(tops).size,
        };
      }),
    }));
    await context.close();
    assert.ok(layout.scroll <= layout.client, `the page is ${layout.scroll}px wide`);
    for (const carousel of layout.carousels) {
      assert.ok(carousel.stepsAsWide, 'a step is not as wide as the track');
      assert.ok(carousel.imagesFit, 'a screenshot is wider than the track');
      assert.equal(carousel.dotRows, 1, 'the dots wrap or are misaligned');
    }
  });
}

carouselTest('without JavaScript the controls stay hidden and the track still scrolls through the steps', async () => {
  const { context, page } = await openCarouselPage(1280, { javaScriptEnabled: false });
  const state = await page.evaluate(() => {
    const carousel = document.querySelector('[data-step-carousel]');
    const track = carousel.querySelector('.step-carousel-track');
    return {
      controlsShown: getComputedStyle(carousel.querySelector('.step-carousel-controls')).display !== 'none',
      scrollable: track.scrollWidth > track.clientWidth,
      overflow: getComputedStyle(track).overflowX,
    };
  });
  await context.close();
  assert.deepEqual(state, { controlsShown: false, scrollable: true, overflow: 'auto' });
});
