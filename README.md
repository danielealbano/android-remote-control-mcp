# Docs site

This branch holds the Starlight project that builds the docs site at [arc.danielealbano.me](https://arc.danielealbano.me), while the pages themselves live in the `docs/` folder of the `main` branch, so this branch never holds content and GitHub Pages never serves it as it is, since the site is built and published by the `Docs site` workflow of `main`.

The workflow checks out the docs of the latest release, the one users download, or of main when a manual run asks for it, next to this branch, and `scripts/sync-docs.mjs` copies them into `src/content/docs`, turning the first heading of each page into its title and the first paragraph into its description, rewriting the links between pages into site routes and the links to other files of the repository into GitHub links, giving every page an edit link to its file on main, or none when the page no longer exists there, counting the tools for the home page, and building the sidebar from the table of contents in `docs/README.md`, where every page must be listed exactly once.

```bash
npm ci
npx playwright install --only-shell chromium
npm test
npm run sync -- ../android-remote-control-mcp/docs
npm run build
npm run test:site
npm run preview
```

The home page, `src/content/docs/index.mdx`, the 404 page and the styles belong to the site and live here, Playwright renders the Mermaid diagrams into SVG images at build time, so the pages ship no diagram JavaScript, and the build fails on a link to a page or an anchor that does not exist, while `npm run test:site` opens the built site in the same browser, with classic scrollbars, to check the header, which keeps only the icon of the app on phones, its links and the mobile menu at the widths where their layout changes, with the font of the machine and with Liberation Sans and DejaVu Sans forced, without cutting the site title, since the header gives up the words of its buttons only as far as the fonts of the visitor need, the star count, the screenshot carousels and their tabs on the pages that have them, the demos dialog of the home page, and that the home page and those pages do not scroll sideways at phone and desktop widths, refusing a build of other sources than the current ones by a hash of their content.

A numbered list in `docs/` that starts at 1, has at least two items, is not inside another list and holds exactly one image in each item is a walkthrough, which GitHub shows as numbered steps with their screenshots and which `src/lib/rehype-step-carousel.mjs` turns into a carousel at build time, while the subsections of a section become tabs when there are at least two and every one holds a walkthrough, such as From a computer and From the phone, both wired up in the browser by `src/lib/step-carousel.mjs` and `src/lib/step-tabs.mjs` through the `MarkdownContent` override, and the annotated screenshots themselves come from `scripts/docs-screenshots/annotate.py` on main. The demo clips of the home page, in `src/components/DemoClips.astro`, open in a dialog that holds the same carousel with the full clips, starting from the one that was clicked, so a visitor can go through all the demos there, while without JavaScript, or with a modifier key, each clip stays a link to its full clip.

The theme in `src/styles/theme.css` takes its colours from the Material 3 scheme of the app, the one in `app/src/main/kotlin/com/danielealbano/androidremotecontrolmcp/ui/theme/Color.kt` on main that the app uses when the phone gives it no dynamic colours, with the surface containers the app does not list derived from its neutral colours at their Material 3 lightness, and the site serves its fonts itself, Roboto and Roboto Mono from the `@fontsource-variable` packages, so no page asks a font service for anything, while the icon in the header and on the home page is the launcher icon of the app, kept in `src/assets/`.

The header links to the website of the author, with its icon in `public/icons/`, and twice to the repository on GitHub, once as a Star button with the star count, which the build reads from the GitHub API, with the token of the workflow in CI, while the browser of every visitor reads the current count from `api.github.com` and keeps it in the session storage of the tab for 10 minutes, so a visit sends at most one request every 10 minutes, with the address of the visitor, to GitHub.
