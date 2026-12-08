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
