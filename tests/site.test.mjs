// Checks the built site in a browser: the header links fit at every width, keep their accessible names, and show
// the star count read from GitHub, and the home page never scrolls sideways. Run it after "npm run build" with
// "npm run test:site".
import assert from 'node:assert/strict';
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';

const DIST = fileURLToPath(new URL('../dist/', import.meta.url));
const PAGE = '/getting-started/install/';
const TYPES = { '.html': 'text/html', '.css': 'text/css', '.js': 'text/javascript', '.svg': 'image/svg+xml', '.png': 'image/png', '.gif': 'image/gif', '.json': 'application/json' };

let server;
let browser;
let base;

function serve(request, response) {
  const urlPath = decodeURIComponent(new URL(request.url, 'http://site').pathname);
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

before(async () => {
  assert.ok(fs.existsSync(path.join(DIST, 'index.html')), 'dist/ is missing: run "npm run build" first');
  server = http.createServer(serve);
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  base = `http://127.0.0.1:${server.address().port}`;
  browser = await chromium.launch();
});

after(async () => {
  await browser?.close();
  await new Promise((resolve) => server?.close(resolve));
});

async function openPage(width, { stars = 4321, stored } = {}) {
  const context = await browser.newContext({ viewport: { width, height: 800 } });
  const requests = [];
  await context.route('https://api.github.com/**', (route) => {
    requests.push(route.request().url());
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ stargazers_count: stars }) });
  });
  if (stored !== undefined) {
    await context.addInitScript((value) => sessionStorage.setItem('arc-mcp-stars', value), String(stored));
  }
  const page = await context.newPage();
  await page.goto(`${base}${PAGE}`);
  return { context, page, requests };
}

for (const width of [320, 360, 390, 412, 799]) {
  test(`the mobile menu fits its buttons at ${width}px`, async () => {
    const { context, page } = await openPage(width);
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

for (const [width, wordsShown] of [[800, false], [900, false], [960, false], [961, true], [993, true], [1015, true], [1280, true]]) {
  test(`the header fits its buttons on one row at ${width}px, ${wordsShown ? 'with' : 'without'} words`, async () => {
    const { context, page } = await openPage(width);
    const layout = await page.evaluate(() => {
      const header = document.querySelector('header.header');
      const links = [...header.querySelectorAll('.header-button')];
      const tops = new Set(links.map((link) => Math.round(link.getBoundingClientRect().top)));
      const heights = new Set(links.map((link) => Math.round(link.getBoundingClientRect().height)));
      const group = header.querySelector('.right-group').getBoundingClientRect();
      return {
        rows: tops.size,
        heights: heights.size,
        right: group.right,
        top: Math.min(...links.map((link) => link.getBoundingClientRect().top)),
        bottom: Math.max(...links.map((link) => link.getBoundingClientRect().bottom)),
        headerBottom: header.getBoundingClientRect().bottom,
        scroll: document.documentElement.scrollWidth,
        labels: links.map((link) => getComputedStyle(link.querySelector('.label')).position),
      };
    });
    await context.close();
    assert.equal(layout.rows, 1);
    assert.equal(layout.heights, 1, 'the buttons have different heights');
    assert.ok(layout.right <= width, `the buttons end at ${layout.right}px`);
    assert.ok(layout.top >= 0 && layout.bottom <= layout.headerBottom, 'the buttons leave the header');
    assert.ok(layout.scroll <= width, `the page scrolls sideways: ${layout.scroll}`);
    assert.deepEqual(layout.labels, Array(3).fill(wordsShown ? 'static' : 'absolute'));
  });
}

test('the header links keep their accessible names without words', async () => {
  const { context, page } = await openPage(900);
  const header = page.locator('header.header');
  await assert.doesNotReject(header.getByRole('link', { name: 'danielealbano.me', exact: true }).waitFor());
  await assert.doesNotReject(header.getByRole('link', { name: /^Star 4\.3k$/ }).waitFor());
  await assert.doesNotReject(header.getByRole('link', { name: 'GitHub', exact: true }).waitFor());
  await context.close();
});

test('the star count comes from GitHub once and fills both copies of the header', async () => {
  const { context, page, requests } = await openPage(1280, { stars: 64636 });
  await page.waitForFunction(() => [...document.querySelectorAll('[data-star-count]')].every((c) => c.textContent === '64.6k'));
  const counts = await page.locator('[data-star-count]').allTextContents();
  await context.close();
  assert.deepEqual(counts, ['64.6k', '64.6k']);
  assert.equal(requests.length, 1);
});

test('the star count stored for the visit is used without asking GitHub', async () => {
  const { context, page, requests } = await openPage(1280, { stored: 910 });
  await page.waitForFunction(() => document.querySelector('[data-star-count]').textContent === '910');
  await context.close();
  assert.equal(requests.length, 0);
});

for (const width of [320, 390, 1280]) {
  test(`the home page does not scroll sideways at ${width}px`, async () => {
    const context = await browser.newContext({ viewport: { width, height: 800 } });
    await context.route('https://api.github.com/**', (route) => route.abort());
    const page = await context.newPage();
    await page.goto(`${base}/`);
    const scroll = await page.evaluate(() => document.documentElement.scrollWidth);
    await context.close();
    assert.ok(scroll <= width, `the home page is ${scroll}px wide`);
  });
}

const CONNECT = '/getting-started/connect-online-agents/';

async function openConnectPage(width, options = {}) {
  const context = await browser.newContext({ viewport: { width, height: 900 }, reducedMotion: 'reduce', ...options });
  await context.route('https://api.github.com/**', (route) => route.abort());
  const page = await context.newPage();
  await page.goto(`${base}${CONNECT}`);
  return { context, page };
}

const carouselState = (page, index = 0) =>
  page.evaluate((i) => {
    const carousel = document.querySelectorAll('[data-step-carousel]')[i];
    return {
      counter: carousel.querySelector('.step-carousel-counter').textContent,
      previousDisabled: carousel.querySelector('.step-carousel-prev').disabled,
      nextDisabled: carousel.querySelector('.step-carousel-next').disabled,
      current: [...carousel.querySelectorAll('.step-carousel-dot')].findIndex((dot) => dot.getAttribute('aria-current') === 'step'),
    };
  }, index);

const waitForCounter = (page, text, index = 0) =>
  page.waitForFunction(
    ([i, expected]) => document.querySelectorAll('[data-step-carousel]')[i].querySelector('.step-carousel-counter').textContent === expected,
    [index, text],
  );

test('the connect page turns each walkthrough into a carousel named after its section', async () => {
  const { context, page } = await openConnectPage(1280);
  const carousels = await page.evaluate(() =>
    [...document.querySelectorAll('[data-step-carousel]')].map((carousel) => ({
      label: carousel.getAttribute('aria-label'),
      steps: carousel.querySelectorAll('.step-carousel-track > li').length,
      lazy: [...carousel.querySelectorAll('img')].every((image) => image.loading === 'lazy'),
      controlsShown: !carousel.querySelector('.step-carousel-controls').hidden,
    })),
  );
  await context.close();
  assert.deepEqual(carousels, [
    { label: 'ChatGPT: From a computer', steps: 7, lazy: true, controlsShown: true },
    { label: 'ChatGPT: From the phone', steps: 8, lazy: true, controlsShown: true },
    { label: 'Gemini: From a computer', steps: 9, lazy: true, controlsShown: true },
    { label: 'Gemini: From the phone', steps: 9, lazy: true, controlsShown: true },
  ]);
});

test('the carousel buttons and dots move one step at a time and stop at both ends', async () => {
  const { context, page } = await openConnectPage(1280);
  const first = page.locator('[data-step-carousel]').first();
  assert.deepEqual(await carouselState(page), { counter: 'Step 1 of 7', previousDisabled: true, nextDisabled: false, current: 0 });
  await first.getByRole('button', { name: 'Next step' }).click();
  await waitForCounter(page, 'Step 2 of 7');
  assert.deepEqual(await carouselState(page), { counter: 'Step 2 of 7', previousDisabled: false, nextDisabled: false, current: 1 });
  await first.getByRole('button', { name: 'Step 7', exact: true }).click();
  await waitForCounter(page, 'Step 7 of 7');
  assert.deepEqual(await carouselState(page), { counter: 'Step 7 of 7', previousDisabled: false, nextDisabled: true, current: 6 });
  await first.getByRole('button', { name: 'Previous step' }).click();
  await waitForCounter(page, 'Step 6 of 7');
  assert.equal((await carouselState(page, 1)).counter, 'Step 1 of 8', 'the other carousels do not move');
  await context.close();
});

test('the carousel follows the arrow, Home and End keys and a swipe of the track', async () => {
  const { context, page } = await openConnectPage(1280);
  const track = page.locator('.step-carousel-track').first();
  await track.focus();
  await page.keyboard.press('ArrowRight');
  await waitForCounter(page, 'Step 2 of 7');
  await page.keyboard.press('End');
  await waitForCounter(page, 'Step 7 of 7');
  await page.keyboard.press('Home');
  await waitForCounter(page, 'Step 1 of 7');
  await track.evaluate((element) => {
    element.scrollLeft = element.clientWidth * 3;
  });
  await waitForCounter(page, 'Step 4 of 7');
  await context.close();
});

for (const width of [320, 390, 800, 1280]) {
  test(`the carousels fit the page at ${width}px, every step as wide as the track and the dots on one line`, async () => {
    const { context, page } = await openConnectPage(width);
    const layout = await page.evaluate(() => ({
      scroll: document.documentElement.scrollWidth,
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
    assert.ok(layout.scroll <= width, `the page is ${layout.scroll}px wide`);
    for (const carousel of layout.carousels) {
      assert.ok(carousel.stepsAsWide, 'a step is not as wide as the track');
      assert.ok(carousel.imagesFit, 'a screenshot is wider than the track');
      assert.equal(carousel.dotRows, 1, 'the dots wrap or are misaligned');
    }
  });
}

test('without JavaScript the controls stay hidden and the track still scrolls through the steps', async () => {
  const { context, page } = await openConnectPage(1280, { javaScriptEnabled: false });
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
