// How much the header links give up when the site title would not fit next to them, measured with the fonts the
// visitor really has, since their widths differ from system to system: level 0 shows every word and the star count,
// level 1 drops the words of Star and GitHub and the star count, and level 2 drops the word of the website too.
export const FIT_LEVELS = ['0', '1', '2'];

// Tries the levels in order and keeps the first one where nothing overflows, or the last one when none fits.
export function fitHeader({ setLevel, overflows }) {
  for (const level of FIT_LEVELS) {
    setLevel(level);
    if (!overflows()) return level;
  }
  return FIT_LEVELS[FIT_LEVELS.length - 1];
}
