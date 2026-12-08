// @ts-check
import fs from 'node:fs';
import { defineConfig } from 'astro/config';
import { unified } from '@astrojs/markdown-remark';
import starlight from '@astrojs/starlight';
import rehypeMermaid from 'rehype-mermaid';
import rehypeStepCarousel from './src/lib/rehype-step-carousel.mjs';
import starlightLinksValidator from 'starlight-links-validator';

const sidebarFile = new URL('./src/generated/sidebar.json', import.meta.url);
if (!fs.existsSync(sidebarFile)) {
  throw new Error('src/generated/sidebar.json is missing: run "npm run sync -- <path-to-docs>" first');
}

export default defineConfig({
  site: 'https://arc.danielealbano.me',
  markdown: {
    // Mermaid diagrams become SVG images at build time, a light and a dark one, so pages ship no
    // mermaid JavaScript, and the screenshot walkthroughs of the docs become carousels.
    processor: unified({ rehypePlugins: [[rehypeMermaid, { strategy: 'img-svg', dark: true }], rehypeStepCarousel] }),
  },
  integrations: [
    starlight({
      title: 'Android Remote Control MCP',
      description:
        'Android Remote Control MCP, ARC MCP in short, runs an MCP server on an Android phone, so AI models such as Claude, ChatGPT and Gemini can read the screen and use the phone from anywhere.',
      // The header links to the website, the star count and GitHub, as buttons with an icon and, where they fit, a word.
      // The content of the pages carries the script of the screenshot carousels.
      components: {
        SocialIcons: './src/components/SocialIcons.astro',
        MarkdownContent: './src/components/MarkdownContent.astro',
      },
      // No editLink here: sync-docs.mjs gives every page its own editUrl, or none, pointing to its file in docs/ of
      // main, since Starlight would append the path of the page inside this project instead.
      sidebar: JSON.parse(fs.readFileSync(sidebarFile, 'utf8')),
      // The icon of the app before the title, which stays as text.
      logo: { src: './src/assets/arc-mcp-icon.png' },
      // Roboto, the font of the app, served by the site, then its theme and the styles of its own components.
      customCss: [
        '@fontsource-variable/roboto',
        '@fontsource-variable/roboto/wght-italic.css',
        '@fontsource-variable/roboto-mono',
        './src/styles/theme.css',
        './src/styles/custom.css',
      ],
      expressiveCode: { styleOverrides: { borderRadius: '0.75rem' } },
      // src/pages/404.astro renders the 404 page, so it is not a docs entry that clashes with this route.
      disable404Route: true,
      plugins: [starlightLinksValidator({ exclude: ['/assets/**'] })],
    }),
  ],
});
